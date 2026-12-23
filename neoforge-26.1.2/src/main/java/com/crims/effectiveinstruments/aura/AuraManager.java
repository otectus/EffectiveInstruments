package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SyncAuraSelectionS2CPacket;
import com.crims.effectiveinstruments.particle.AuraNoteParticleOptions;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.PlayerPerformer;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.StopReason;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Stationary-tier performance state and aura application, for players and NPC
 * performers.
 *
 * <p>1.7.0 (handoff §2, §3):
 * <ul>
 *   <li>The state stores the chosen aura <em>id</em> and re-resolves it against the
 *       published registry on every use, so a reload that changes an aura's radius,
 *       effects or amplifier under the same id takes effect at once, and a removed or
 *       disabled aura falls back to the instrument default.</li>
 *   <li>Choices are {@link SelectionMode Default / Off / explicit} per instrument and
 *       persist in {@link AuraSelections}. The server's resolved choice is always
 *       sent back to the client.</li>
 *   <li>A performance is bound to an {@link InstrumentSession}: changing instrument
 *       (or hand, or placed block) rebinds the choice, clears the note window and
 *       releases the effects of the previous aura.</li>
 *   <li>All timing uses {@link GameClock}; the first qualifying note applies at once
 *       and later per-note scans are coalesced to
 *       {@code general.immediateApplyMinIntervalTicks}.</li>
 *   <li>{@code general.enabled} gates every application path; switching it off
 *       releases EI-owned effects and spell sessions while instruments keep playing.</li>
 *   <li>State is server-scoped (cleared when the server stops) and remembers the
 *       dimension it applied effects in, so cleanup reaches the originating level.</li>
 * </ul>
 * Server thread only.
 */
public class AuraManager {

    private static final Map<UUID, PlayerAuraState> STATES = new HashMap<>();
    private static final Set<UUID> ACTIVE = new HashSet<>();
    /** Whether the master switch was on at the previous tick (transition cleanup). */
    private static boolean wasEnabled = true;

    /** Per-performer stationary state. */
    public static class PlayerAuraState {
        @Nullable InstrumentSession session;
        SelectionMode mode = SelectionMode.DEFAULT;
        @Nullable String explicitAuraId;
        /** Resolved aura id that runs, or {@code null} (Off / none). */
        @Nullable String activeAuraId;
        SelectionRules.Reason reason = SelectionRules.Reason.NO_MAPPING;
        @Nullable ResourceKey<Level> appliedIn;
        final ActivationWindow window = new ActivationWindow();
        long lastImmediateApplyTick = GameClock.NEVER;
        long lastSelectionTick = GameClock.NEVER;
        long lastOpenPacketTick = GameClock.NEVER;
        long lastPruneTick = GameClock.NEVER;
        boolean instrumentOpen = false;
        boolean wasActive = false;
        int lastTargetCount = 0;
        /** Effects this performer applied this session (for switch-time release). */
        final Set<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>> appliedEffects = new HashSet<>();

        /** The aura that currently runs (resolved against the registry), or {@code null}. */
        @Nullable
        public AuraPreset getSelectedAura() {
            return activeAuraId == null ? null : AuraRegistry.getById(activeAuraId).orElse(null);
        }

        @Nullable
        public String getActiveAuraId() {
            return activeAuraId;
        }

        public SelectionMode getMode() {
            return mode;
        }

        public SelectionRules.Reason getReason() {
            return reason;
        }

        @Nullable
        public Identifier getCurrentInstrumentId() {
            return session == null ? null : session.instrumentId();
        }

        @Nullable
        public InstrumentSession getSession() {
            return session;
        }

        public boolean isInstrumentOpen() {
            return instrumentOpen;
        }

        /** Targets currently holding one of this performer's effects (accepted contributions). */
        public int getAffectedTargetCount() {
            return lastTargetCount;
        }

        public long getLastSelectionTick() {
            return lastSelectionTick;
        }

        public void markSelectionTime(long gameTick) {
            this.lastSelectionTick = gameTick;
        }

        public long getLastOpenPacketTick() {
            return lastOpenPacketTick;
        }

        public void markOpenPacketTime(long gameTick) {
            this.lastOpenPacketTick = gameTick;
        }

        public int notesInWindow(long now) {
            return window.notesInWindow(now, thresholdWindow());
        }

        public long lastNoteTick() {
            return window.lastNote();
        }

        boolean isActive(long now) {
            if (activeAuraId == null) return false;
            return window.isActive(now, noteWindow(), thresholdWindow(), thresholdMin());
        }

        /** Playing (notes within the window), regardless of whether an aura is selected. */
        public boolean isPlaying(long now) {
            return window.isActive(now, noteWindow(), thresholdWindow(), thresholdMin());
        }
    }

    static int noteWindow() {
        return EIServerConfig.safe(EIServerConfig.NOTE_WINDOW_TICKS, 100);
    }

    static int thresholdWindow() {
        return EIServerConfig.safe(EIServerConfig.NOTE_THRESHOLD_WINDOW_TICKS, 40);
    }

    static int thresholdMin() {
        return EIServerConfig.safe(EIServerConfig.NOTE_THRESHOLD_MIN, 1);
    }

    // --- Sessions and selection -------------------------------------------------

    /**
     * Authoritative "instrument opened" (backend server event). Binds the session
     * and resolves the stored choice.
     */
    public static void onInstrumentOpen(ServerPlayer player, @Nullable InstrumentSession session) {
        PlayerAuraState state = getOrCreate(player.getUUID());
        state.instrumentOpen = true;
        ACTIVE.add(player.getUUID());
        if (session != null) bindSession(player, state, session);
    }

    /** Pre-1.7.0 signature (no session details). */
    public static void onInstrumentOpen(Player player) {
        if (player instanceof ServerPlayer sp) onInstrumentOpen(sp, null);
    }

    /**
     * Client annotation of which stationary instrument is open. It never overrides
     * a session the backend already reported; it fills one in when none exists (API
     * backends, third-party screens) and always answers with the authoritative choice.
     */
    public static void onInstrumentIdReceived(ServerPlayer player, Identifier instrumentId) {
        PlayerAuraState state = getOrCreate(player.getUUID());
        InstrumentSession s = state.session;
        if (s == null || !state.instrumentOpen) {
            bindSession(player, state, new InstrumentSession(instrumentId, null, null, player.level().dimension()));
            return;
        }
        if (s.isPlaced() && !s.instrumentId().equals(instrumentId)) {
            // Placed instruments: the backend reported the block, the screen names the
            // instrument. Keep the block, adopt the instrument id.
            bindSession(player, state, new InstrumentSession(instrumentId, null, s.blockPos(), s.dimension()));
            return;
        }
        sendSelection(player, state, false);
    }

    /**
     * Bind a performer to a session. A different instrument, hand or placed block
     * rebinds: the previous aura's effects are released, the note window restarts,
     * and the stored choice for the new instrument is resolved.
     */
    static void bindSession(ServerPlayer player, PlayerAuraState state, InstrumentSession session) {
        if (state.session != null && state.session.refinedBy(session)) {
            // Same instrument, now with the hand it is played in: keep the choice and window.
            state.session = session;
            return;
        }
        if (state.session != null && state.session.sameAs(session)) {
            if (state.activeAuraId == null && state.mode != SelectionMode.OFF) resolve(player, state);
            sendSelection(player, state, false);
            return;
        }
        if (state.session != null) {
            releaseEffects(player.level().getServer(), player.getUUID(), state);
            PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.STATIONARY, StopReason.CLOSED);
            state.window.reset();
            state.lastImmediateApplyTick = GameClock.NEVER;
        }
        state.session = session;
        AuraSelections.Choice choice = AuraSelections.get(player.level().getServer())
                .get(player.getUUID(), BuffTier.STATIONARY, session.instrumentId());
        state.mode = choice.mode();
        state.explicitAuraId = choice.auraId();
        resolve(player, state);
        sendSelection(player, state, false);
    }

    /** Re-resolve the stored choice against the published registry. Returns true when the aura changed. */
    static boolean resolve(@Nullable ServerPlayer player, PlayerAuraState state) {
        return resolve(player == null ? null : player.getUUID(), player, state);
    }

    /** Resolve for any performer; {@code id} releases the previous aura's effects on a change. */
    static boolean resolve(@Nullable UUID id, @Nullable ServerPlayer player, PlayerAuraState state) {
        Identifier instrument = state.session == null ? null : state.session.instrumentId();
        SelectionRules.Outcome out = AuraRegistry.resolveChoice(BuffTier.STATIONARY, instrument,
                new AuraSelections.Choice(state.mode, state.explicitAuraId));
        boolean changed = !java.util.Objects.equals(out.auraId(), state.activeAuraId);
        if (changed && state.activeAuraId != null) {
            MinecraftServer server = player != null ? player.level().getServer() : ServerLifecycleHooks.getCurrentServer();
            if (id != null) releaseEffects(server, id, state);
        }
        state.activeAuraId = out.auraId();
        state.reason = out.reason();
        return changed;
    }

    /** Result of a selection request. */
    public enum SelectResult { ACCEPTED, REJECTED, THROTTLED, NO_INSTRUMENT }

    /**
     * Apply a player's stationary choice for the open instrument. Validated against
     * {@link SelectionRules}; the authoritative state is always sent back.
     */
    public static SelectResult selectStationary(ServerPlayer player, @Nullable Identifier instrumentId,
                                                AuraSelections.Choice choice) {
        PlayerAuraState state = getOrCreate(player.getUUID());
        long now = player.level().getGameTime();
        if (GameClock.within(now, state.lastSelectionTick, 5)) {
            sendSelection(player, state, true);
            return SelectResult.THROTTLED;
        }
        state.lastSelectionTick = now;
        if (instrumentId != null && (state.session == null || !state.session.instrumentId().equals(instrumentId))) {
            bindSession(player, state, new InstrumentSession(instrumentId, null, null, player.level().dimension()));
        }
        if (state.session == null) {
            sendSelection(player, state, true);
            return SelectResult.NO_INSTRUMENT;
        }
        if (choice.mode() == SelectionMode.EXPLICIT) {
            Map<String, SelectionRules.PresetView> views = AuraRegistry.presetViews();
            if (!SelectionRules.accepts(BuffTier.STATIONARY, choice.auraId(),
                    InstrumentAuraMapping.table().view(state.session.instrumentId()), views, views.values())) {
                EffectiveInstrumentsMod.LOGGER.debug("Player {} chose aura '{}' not allowed for '{}'",
                        player.getName().getString(), choice.auraId(), state.session.instrumentId());
                sendSelection(player, state, true);
                return SelectResult.REJECTED;
            }
        }
        AuraSelections.get(player.level().getServer()).set(player.getUUID(), BuffTier.STATIONARY,
                state.session.instrumentId(), choice);
        state.mode = choice.mode();
        state.explicitAuraId = choice.auraId();
        if (resolve(player, state)) {
            PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.STATIONARY, StopReason.AURA_CHANGED);
            state.lastImmediateApplyTick = GameClock.NEVER;
        }
        sendSelection(player, state, false);
        return SelectResult.ACCEPTED;
    }

    /** Legacy: force a preset (GameTests, API). Stored as an explicit choice. */
    public static void setAuraSelection(ServerPlayer player, AuraPreset preset) {
        PlayerAuraState state = getOrCreate(player.getUUID());
        state.mode = SelectionMode.EXPLICIT;
        state.explicitAuraId = preset.id();
        if (!java.util.Objects.equals(state.activeAuraId, preset.id())) {
            releaseEffects(player.level().getServer(), player.getUUID(), state);
        }
        state.activeAuraId = preset.id();
        state.reason = SelectionRules.Reason.EXPLICIT;
    }

    /** Legacy: clear the running aura (it resolves again on the next session). */
    public static void clearAuraSelection(ServerPlayer player) {
        PlayerAuraState state = STATES.get(player.getUUID());
        if (state == null) return;
        releaseEffects(player.level().getServer(), player.getUUID(), state);
        state.activeAuraId = null;
    }

    static void sendSelection(ServerPlayer player, PlayerAuraState state, boolean rejected) {
        Identifier instrument = state.session == null ? null : state.session.instrumentId();
        EIPacketHandler.sendToPlayer(new SyncAuraSelectionS2CPacket(BuffTier.STATIONARY, instrument, state.mode,
                state.activeAuraId, state.reason, rejected, AuraRegistry.revision()), player);
    }

    // --- Notes -----------------------------------------------------------------

    public static void onNotePlayed(ServerPlayer player) {
        onNotePlayed((IAuraPerformer) new PlayerPerformer(player, PerformerTier.STATIONARY));
    }

    /**
     * Record one played note. Players resolve their choice through the session;
     * NPCs (no UI) resolve their stored companion choice or the held instrument's
     * default.
     */
    public static void onNotePlayed(IAuraPerformer performer) {
        LivingEntity entity = performer.entity();
        PlayerAuraState state = getOrCreate(entity.getUUID());
        state.window.record(entity.level().getGameTime(), thresholdWindow());
        ACTIVE.add(entity.getUUID());
        if (!performer.isPlayer()) bindNpcInstrument(performer, state);
    }

    /** NPC performers: bind the held instrument and resolve their (companion) choice or the default. */
    private static void bindNpcInstrument(IAuraPerformer performer, PlayerAuraState state) {
        net.minecraft.world.item.ItemStack stack = performer.instrumentStack();
        if (stack.isEmpty()) return;
        Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId == null) return;
        LivingEntity entity = performer.entity();
        InstrumentSession session = new InstrumentSession(itemId, performer.instrumentHand(), null, entity.level().dimension());
        if (state.session != null && state.session.sameAs(session) && state.activeAuraId != null) return;
        if (state.session != null && !state.session.sameAs(session)) {
            releaseEffects(entity.level().getServer(), entity.getUUID(), state);
            state.window.reset();
            state.window.record(entity.level().getGameTime(), thresholdWindow());
        }
        state.session = session;
        AuraSelections.Choice choice = AuraSelections.get(entity.level().getServer())
                .get(entity.getUUID(), BuffTier.STATIONARY, itemId);
        state.mode = choice.mode();
        state.explicitAuraId = choice.auraId();
        resolve(entity.getUUID(), null, state);
    }

    /**
     * Apply the running aura to nearby targets now (per note). The first qualifying
     * note applies immediately; later calls within
     * {@code general.immediateApplyMinIntervalTicks} are coalesced (every note still
     * counts toward activation and wear). Spell auras feed the scheduler instead.
     */
    public static void applyAuraNow(ServerPlayer player) {
        applyAuraNow((IAuraPerformer) new PlayerPerformer(player, PerformerTier.STATIONARY));
    }

    public static void applyAuraNow(IAuraPerformer performer) {
        if (!EIServerConfig.aurasEnabledSafe()) return;
        LivingEntity entity = performer.entity();
        PlayerAuraState state = STATES.get(entity.getUUID());
        if (state == null) return;
        if (state.activeAuraId == null && !performer.isPlayer()) bindNpcInstrument(performer, state);
        long now = entity.level().getGameTime();
        if (!state.isActive(now)) return;
        Optional<AuraPreset> current = AuraRegistry.getById(state.activeAuraId);
        if (current.isEmpty() || !current.get().enabled()) return;
        AuraPreset aura = current.get();
        if (aura.isSpell()) {
            PerformanceSpellScheduler.onActivity(performer, PerformerTier.STATIONARY, aura);
            return;
        }
        int minInterval = EIServerConfig.safe(EIServerConfig.IMMEDIATE_APPLY_MIN_INTERVAL_TICKS, 4);
        if (GameClock.within(now, state.lastImmediateApplyTick, minInterval)) return;
        state.lastImmediateApplyTick = now;
        applyAuraEffects(performer, state, aura);
    }

    // --- Close / lifecycle ------------------------------------------------------

    public static void onInstrumentClose(Player player) {
        PlayerAuraState state = STATES.get(player.getUUID());
        if (state != null) {
            releaseEffects(player.level().getServer(), player.getUUID(), state);
            state.instrumentOpen = false;
            state.session = null;
            state.activeAuraId = null;
            state.window.reset();
            state.lastImmediateApplyTick = GameClock.NEVER;
        }
        ACTIVE.remove(player.getUUID());
        PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.STATIONARY, StopReason.CLOSED);
    }

    /** Broken instrument: end the performance (effects released, spell stopped). */
    public static void onInstrumentBroken(LivingEntity performer) {
        PerformanceSpellScheduler.stopTier(performer.getUUID(), PerformerTier.STATIONARY, StopReason.BROKEN);
        if (performer instanceof Player p) {
            onInstrumentClose(p);
        } else {
            stopPerformer(performer.getUUID(), StopReason.BROKEN);
        }
    }

    /** End any performer's stationary state (NPC stop, death, unload, dimension change). */
    public static void stopPerformer(UUID id, StopReason reason) {
        PlayerAuraState state = STATES.remove(id);
        ACTIVE.remove(id);
        if (state != null) releaseEffects(ServerLifecycleHooks.getCurrentServer(), id, state);
        PerformanceSpellScheduler.stop(id, reason);
    }

    public static void onPlayerLogout(UUID playerId) {
        stopPerformer(playerId, StopReason.LOGOUT);
    }

    /** Server stopped: forget every performer (state is server-scoped). */
    public static void clearForServerStop() {
        STATES.clear();
        ACTIVE.clear();
        wasEnabled = true;
    }

    /**
     * Registry republished (reload, provider refresh, operator edit): re-resolve every
     * performer's choice against the new data and resync players whose aura changed.
     */
    public static void reconcileAll(MinecraftServer server) {
        for (Map.Entry<UUID, PlayerAuraState> e : STATES.entrySet()) {
            PlayerAuraState state = e.getValue();
            if (state.session == null) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player != null) {
                AuraSelections.Choice choice = AuraSelections.get(server)
                        .get(player.getUUID(), BuffTier.STATIONARY, state.session.instrumentId());
                state.mode = choice.mode();
                state.explicitAuraId = choice.auraId();
                if (resolve(player, state)) state.lastImmediateApplyTick = GameClock.NEVER;
                sendSelection(player, state, false);
            } else {
                String before = state.activeAuraId;
                state.activeAuraId = null;
                if (before != null) releaseEffects(server, e.getKey(), state);
            }
        }
    }

    @Nullable
    public static PlayerAuraState getState(UUID playerId) {
        return STATES.get(playerId);
    }

    /** Re-send a player's authoritative stationary choice (login / resync). */
    public static void resendSelection(ServerPlayer player) {
        PlayerAuraState state = STATES.get(player.getUUID());
        if (state != null) sendSelection(player, state, false);
    }

    // --- Tick -------------------------------------------------------------------

    public static void onServerTick(ServerLevel level) {
        long gameTime = level.getGameTime();
        boolean enabled = EIServerConfig.aurasEnabledSafe();
        if (!enabled) {
            if (wasEnabled) releaseAll(level.getServer(), StopReason.DISABLED);
            wasEnabled = false;
            return;
        }
        wasEnabled = true;

        if (level.dimension() == Level.OVERWORLD && gameTime % 1200 == 0) EffectLedger.pruneExpired(gameTime);

        int interval = EIServerConfig.safe(EIServerConfig.AURA_TICK_INTERVAL, 10);
        if (gameTime % interval != 0) return;

        boolean debug = EIServerConfig.safe(EIServerConfig.DEBUG_MODE, false);
        long tickStartNanos = debug ? System.nanoTime() : 0L;
        int activeCount = 0;

        for (UUID musicianId : List.copyOf(ACTIVE)) {
            PlayerAuraState state = STATES.get(musicianId);
            if (state == null) {
                ACTIVE.remove(musicianId);
                continue;
            }
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(musicianId);
            if (player == null || player.level() != level) continue; // NPCs are note-driven
            if (!validatePlacedSession(player, state)) {
                onInstrumentClose(player);
                continue;
            }
            boolean active = state.isActive(gameTime);
            if (!active) {
                if (state.wasActive) {
                    state.wasActive = false;
                    releaseEffects(level.getServer(), musicianId, state);
                }
                continue;
            }
            state.wasActive = true;
            Optional<AuraPreset> current = AuraRegistry.getById(state.activeAuraId);
            if (current.isEmpty() || !current.get().enabled()) {
                if (resolve(player, state)) sendSelection(player, state, false);
                continue;
            }
            AuraPreset aura = current.get();
            if (!aura.isSpell()) applyAuraEffects(new PlayerPerformer(player, PerformerTier.STATIONARY), state, aura);
            spawnAuraNotes(player, aura, aura.getEffectiveRadius());
            activeCount++;
            if (debug) {
                EffectiveInstrumentsMod.LOGGER.info("[EI debug] aura={} offensive={} targets={} player={}",
                        aura.id(), aura.isOffensive(), state.lastTargetCount, player.getName().getString());
            }
        }
        if (debug && activeCount > 0) {
            EffectiveInstrumentsMod.LOGGER.info("[EI debug] tick={} level={} musicians={} elapsedUs={} ledgerTargets={}",
                    gameTime, level.dimension().identifier(), activeCount,
                    (System.nanoTime() - tickStartNanos) / 1000L, EffectLedger.size());
        }
    }

    /** A placed-instrument session ends when the block is gone or the player walked away. */
    private static boolean validatePlacedSession(ServerPlayer player, PlayerAuraState state) {
        InstrumentSession s = state.session;
        if (s == null || !s.isPlaced()) return true;
        return isPlacedSessionValid(player, s);
    }

    /** True when {@code s} is a placed session whose block is loaded, present, and within reach. */
    public static boolean isPlacedSessionValid(ServerPlayer player, @Nullable InstrumentSession s) {
        if (s == null || !s.isPlaced()) return false;
        if (player.level().dimension() != s.dimension()) return false;
        if (!player.level().isLoaded(s.blockPos())) return false;
        net.minecraft.world.level.block.state.BlockState bs = player.level().getBlockState(s.blockPos());
        Identifier blockId = BuiltInRegistries.BLOCK.getKey(bs.getBlock());
        if (!isValidPlacedBlockState(s.instrumentId(), blockId, bs)) return false;
        double r = InstrumentSession.PLACED_INSTRUMENT_RANGE + 2;
        return player.distanceToSqr(s.blockPos().getCenter()) <= r * r;
    }

    /**
     * True when {@code state} at a placed block position represents a valid active instrument:
     * non-air, not an empty {@code evenmoreinstruments:keyboard_stand} ({@code has_keyboard=false}),
     * and either matching {@code instrumentId} directly ({@link #isMatchingPlacedBlock}) or owning
     * a block entity in the same namespace as {@code instrumentId}.
     */
    public static boolean isValidPlacedBlockState(@Nullable Identifier instrumentId,
                                                  @Nullable Identifier blockId,
                                                  net.minecraft.world.level.block.state.BlockState state) {
        if (state == null || state.isAir() || blockId == null) return false;
        if ("evenmoreinstruments".equals(blockId.getNamespace()) && "keyboard_stand".equals(blockId.getPath())) {
            for (net.minecraft.world.level.block.state.properties.Property<?> prop : state.getProperties()) {
                if (prop instanceof net.minecraft.world.level.block.state.properties.BooleanProperty bp
                        && "has_keyboard".equals(bp.getName())
                        && Boolean.FALSE.equals(state.getValue(bp))) {
                    return false;
                }
            }
        }
        if (instrumentId == null) return state.hasBlockEntity();
        return isMatchingPlacedBlock(instrumentId, blockId)
                || (state.hasBlockEntity() && blockId.getNamespace().equals(instrumentId.getNamespace()));
    }

    /** True when {@code blockId} matches {@code instrumentId} (including {@code keyboard_stand} -> {@code keyboard}). */
    public static boolean isMatchingPlacedBlock(@Nullable Identifier instrumentId, @Nullable Identifier blockId) {
        if (instrumentId == null || blockId == null) return false;
        if (instrumentId.equals(blockId)) return true;
        return "evenmoreinstruments".equals(instrumentId.getNamespace())
                && "keyboard".equals(instrumentId.getPath())
                && "evenmoreinstruments".equals(blockId.getNamespace())
                && "keyboard_stand".equals(blockId.getPath());
    }

    /** Master switch turned off: release every EI-owned effect and spell session. */
    private static void releaseAll(MinecraftServer server, StopReason reason) {
        for (Map.Entry<UUID, PlayerAuraState> e : STATES.entrySet()) {
            releaseEffects(server, e.getKey(), e.getValue());
            e.getValue().wasActive = false;
        }
        PerformanceSpellScheduler.invalidateAll(reason);
        MobileBridge.releaseAll(server);
    }

    // --- Application --------------------------------------------------------------

    private static void applyAuraEffects(IAuraPerformer source, PlayerAuraState state, AuraPreset aura) {
        int radius = aura.getEffectiveRadius();
        int duration = aura.getEffectiveDuration();
        TargetingProfile profile = aura.isOffensive() ? TargetingProfiles.offensive() : TargetingProfiles.positive();
        state.appliedIn = source.entity().level().dimension();
        AuraApplicator.apply(source, aura, radius, duration, profile);
        for (AuraPreset.EffectEntry e : aura.effects()) state.appliedEffects.add(e.effect());
        state.lastTargetCount = EffectLedger.activeTargetCount(source.entity().getUUID(), source.entity().level().getGameTime());
    }

    /** Release everything this performer applied (see {@link EffectLedger#release}). */
    static void releaseEffects(@Nullable MinecraftServer server, UUID performer, PlayerAuraState state) {
        if (server != null) EffectLedger.release(server, performer, null);
        state.appliedEffects.clear();
        state.lastTargetCount = 0;
    }

    /** Legacy entry point: release the player's current aura effects. */
    public static void onAuraSwitch(ServerPlayer player) {
        PlayerAuraState state = STATES.get(player.getUUID());
        if (state != null) releaseEffects(player.level().getServer(), player.getUUID(), state);
    }

    // --- Particles ----------------------------------------------------------------

    public static void spawnAuraNotes(ServerPlayer source, AuraPreset aura, int radius) {
        spawnAuraNotes((LivingEntity) source, aura, radius);
    }

    /**
     * Aura-note particle plume around a performer (players at +0.5 above the feet,
     * NPCs at head height). Nothing is spawned while the master switch is off.
     */
    public static void spawnAuraNotes(LivingEntity source, AuraPreset aura, int radius) {
        if (!(source.level() instanceof ServerLevel level)) return;
        if (!EIServerConfig.aurasEnabledSafe()) return;
        int color = aura.color();
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        AuraNoteParticleOptions options = new AuraNoteParticleOptions(r, g, b);
        int count = Math.min(3 + radius / 4, 12);
        double yBase = source instanceof ServerPlayer ? 0.5 : source.getBbHeight() * 0.7;
        for (int i = 0; i < count; i++) {
            double angle = level.getRandom().nextDouble() * Math.PI * 2;
            double dist = radius <= 1
                    ? level.getRandom().nextDouble() * Math.max(radius, 0.5)
                    : 1.0 + level.getRandom().nextDouble() * (radius - 1);
            level.sendParticles(options, source.getX() + Math.cos(angle) * dist,
                    source.getY() + yBase + level.getRandom().nextDouble() * 2.0,
                    source.getZ() + Math.sin(angle) * dist, 1, 0, 0.02, 0, 0);
        }
    }

    // --- Queries ------------------------------------------------------------------

    /** True when the performer's stationary aura is running (notes in window and an aura resolved). */
    public static boolean isActive(UUID playerId, long currentGameTime) {
        PlayerAuraState state = STATES.get(playerId);
        return state != null && state.isActive(currentGameTime);
    }

    /** Alias kept for diagnostics callers. */
    public static boolean isActiveTest(UUID playerId, long currentGameTime) {
        return isActive(playerId, currentGameTime);
    }

    /** Performers (players and NPCs) with recent stationary activity. */
    public static java.util.Set<UUID> activePerformerIds() {
        return java.util.Set.copyOf(ACTIVE);
    }

    /** Stationary performers currently tracked (diagnostics). */
    public static int trackedCount() {
        return STATES.size();
    }

    private static PlayerAuraState getOrCreate(UUID playerId) {
        return STATES.computeIfAbsent(playerId, k -> new PlayerAuraState());
    }

    /** Bridge to the mobile tier without a compile-time cycle in the call graph. */
    private static final class MobileBridge {
        static void releaseAll(MinecraftServer server) {
            com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler.releaseAll(server);
        }
    }
}

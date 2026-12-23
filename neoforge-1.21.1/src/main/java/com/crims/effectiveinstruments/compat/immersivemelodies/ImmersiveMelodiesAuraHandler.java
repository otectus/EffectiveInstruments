package com.crims.effectiveinstruments.compat.immersivemelodies;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraApplicator;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.AuraSelections;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.EffectLedger;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.aura.SelectionRules;
import com.crims.effectiveinstruments.aura.TargetingProfile;
import com.crims.effectiveinstruments.aura.TargetingProfiles;
import com.crims.effectiveinstruments.compat.TemporaryPropFilter;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SyncAuraSelectionS2CPacket;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.PlayerPerformer;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.StopReason;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mobile tier (Immersive Melodies) pulse loop for players and NPC performers.
 *
 * <p>Activation (1.7.0, handoff §2.3, §3):
 * <ul>
 *   <li><b>Autoplay</b> — IM's {@code playing=true} flag on a held instrument
 *       (main hand first, then off hand). Charged per pulse.</li>
 *   <li><b>Free play</b> — server-observed free-play notes
 *       ({@code NoteBroadcastRequest}) while the instrument whose IM screen is open
 *       is held. Charged per verified pulse. A quiet screen (browsing melodies) does
 *       nothing.</li>
 *   <li><b>Compatibility mode</b> — only when the free-play hook is unavailable for
 *       the installed IM version: an open screen with the instrument held activates
 *       legacy auras without wear (documented); spell auras never run this way.</li>
 * </ul>
 * One aura source per musician: autoplay wins over free play, and the stationary
 * tier suppresses the mobile tier while it is active (configurable).
 *
 * <p>Lifecycle: an IM screen open is throttled (5 ticks); a close is applied at
 * once and idempotently for the matching instrument, and the aura then lingers for
 * {@code mobileTier.lingerTicks} before its effects are released. Runtime state is
 * server-scoped, remembers the dimension it applied effects in, and is retired on
 * logout, death, dimension change, NPC removal and server stop. Discovery of
 * autoplay without an open screen runs per dimension. All timing uses
 * {@link GameClock}. Server thread only.
 */
public final class ImmersiveMelodiesAuraHandler {

    /** Upper bound of a mobile preset's own radius (matches the published build). */
    static final int MOBILE_RADIUS_CAP = 32;
    private static final int DISCOVERY_PULSE_INTERVAL = 4;

    private static final Map<UUID, MobileAuraState> STATES = new HashMap<>();
    private static final Map<UUID, Long> LAST_OPEN_PACKET_TICK = new HashMap<>();
    private static final Set<UUID> ACTIVE_MOBILE_MUSICIANS = ConcurrentHashMap.newKeySet();
    /** NPC performer → dimension it registered in. */
    private static final Map<UUID, ResourceKey<Level>> ACTIVE_MOBILE_NPCS = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, Long> LAST_DISCOVERY = new HashMap<>();

    /** Per-performer mobile state. */
    static final class MobileAuraState {
        @Nullable String activeAuraId;
        @Nullable ResourceLocation instrumentId;
        @Nullable ResourceKey<Level> appliedIn;
        long lastActiveTick = GameClock.NEVER;
        @Nullable ResourceLocation screenOpenInstrumentId;
        long lastVerifiedNoteTick = GameClock.NEVER;
        int verifiedNotesSincePulse = 0;
        int lastTargetCount = 0;
        boolean suppressed = false;
        @Nullable String lastSentAuraId;
        @Nullable ResourceLocation lastSentInstrument;
        long lastSelectionTick = GameClock.NEVER;
    }

    // --- Tick ---------------------------------------------------------------------

    public static void onServerTick(ServerLevel level) {
        if (!ImmersiveMelodiesCompat.isAvailable()) return;
        if (!EIServerConfig.safe(EIServerConfig.MOBILE_TIER_ENABLED, Boolean.TRUE)) return;
        if (!EIServerConfig.aurasEnabledSafe()) return;

        long gameTime = level.getGameTime();
        int pulse = EIServerConfig.safe(EIServerConfig.MOBILE_PULSE_INTERVAL_TICKS, 20);
        if (gameTime % pulse != 0) return;
        MinecraftServer server = level.getServer();

        for (UUID uuid : List.copyOf(ACTIVE_MOBILE_MUSICIANS)) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p == null) {
                retire(server, uuid);
                continue;
            }
            if (p.serverLevel() != level) continue;
            tickPlayer(level, p, gameTime);
        }

        Long last = LAST_DISCOVERY.get(level.dimension());
        if (GameClock.elapsed(gameTime, last == null ? GameClock.NEVER : last, (long) DISCOVERY_PULSE_INTERVAL * pulse)) {
            LAST_DISCOVERY.put(level.dimension(), gameTime);
            for (ServerPlayer p : level.players()) {
                if (ACTIVE_MOBILE_MUSICIANS.contains(p.getUUID())) continue;
                if (ImmersiveMelodiesCompat.findActivePlayingStack(p) != null) {
                    ACTIVE_MOBILE_MUSICIANS.add(p.getUUID());
                    tickPlayer(level, p, gameTime);
                }
            }
        }

        for (Map.Entry<UUID, ResourceKey<Level>> e : List.copyOf(ACTIVE_MOBILE_NPCS.entrySet())) {
            if (!e.getValue().equals(level.dimension())) continue; // active in another level
            Entity entity = level.getEntity(e.getKey());
            if (!(entity instanceof LivingEntity living) || !living.isAlive()) {
                unregisterActiveMobileNpc(e.getKey());
                continue;
            }
            IAuraPerformer perf = PerformerRegistry.wrap(living, PerformerTier.MOBILE).orElse(null);
            if (perf == null) {
                unregisterActiveMobileNpc(e.getKey());
                continue;
            }
            tickPerformer(level, perf, gameTime);
        }
    }

    private static void tickPlayer(ServerLevel level, ServerPlayer player, long gameTime) {
        MobileAuraState state = STATES.computeIfAbsent(player.getUUID(), id -> new MobileAuraState());

        if (EIServerConfig.safe(EIServerConfig.SUPPRESS_MOBILE_WHEN_STATIONARY_ACTIVE, Boolean.TRUE)
                && AuraManager.isActive(player.getUUID(), gameTime)) {
            // Stationary tier wins. Stay in the active set so the mobile aura resumes
            // on the next pulse after the stationary performance ends.
            clearImmediate(level.getServer(), player.getUUID(), state);
            state.suppressed = true;
            return;
        }
        state.suppressed = false;

        ImmersiveMelodiesCompat.HeldInstrument held = ImmersiveMelodiesCompat.findActivePlayingStack(player);
        ResourceLocation instrumentId;
        ItemStack stack;
        boolean autoplay = held != null;
        if (autoplay) {
            instrumentId = held.instrumentId();
            stack = held.stack();
        } else {
            instrumentId = state.screenOpenInstrumentId;
            stack = resolveHeldStackFor(player, instrumentId);
        }
        int freePlayNotes = state.verifiedNotesSincePulse;
        state.verifiedNotesSincePulse = 0;
        if (instrumentId == null || stack == null || TemporaryPropFilter.isTemporaryProp(stack)) {
            PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.MOBILE, StopReason.SILENCE);
            handleIdle(level, player.getUUID(), state, gameTime, true);
            return;
        }
        if (InstrumentDurability.isBroken(stack)) {
            clearImmediate(level.getServer(), player.getUUID(), state);
            PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.MOBILE, StopReason.BROKEN);
            return;
        }

        boolean hookAvailable = ImmersiveMelodiesFreePlay.hookApplied();
        boolean verifiedFreePlay = !autoplay && isVerifiedFreePlay(state, instrumentId, gameTime);
        boolean compatScreenOnly = !autoplay && !hookAvailable && instrumentId.equals(state.screenOpenInstrumentId);
        boolean playing = autoplay || verifiedFreePlay;
        if (!playing && !compatScreenOnly) {
            PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.MOBILE, StopReason.SILENCE);
            handleIdle(level, player.getUUID(), state, gameTime, true);
            return;
        }

        AuraPreset aura = MobileInstrumentAuraMapping.resolveFor(player.getServer(), player.getUUID(), instrumentId);
        syncSelectionIfChanged(player, state, instrumentId, aura);
        if (aura == null || (aura.isSpell() && !playing)) {
            // Off / no aura for this instrument: the instrument plays, EI adds nothing.
            switchAura(level.getServer(), player.getUUID(), state, null, instrumentId);
            state.lastActiveTick = gameTime;
            if (playing) chargePulse(level, player.getUUID(), state, player, stack, null);
            return;
        }
        switchAura(level.getServer(), player.getUUID(), state, aura.id(), instrumentId);
        state.lastActiveTick = gameTime;

        int radius = resolveMobileRadius(aura);
        PlayerPerformer perf = new PlayerPerformer(player, PerformerTier.MOBILE);
        if (aura.isSpell()) {
            PerformanceSpellScheduler.onActivity(perf, PerformerTier.MOBILE, aura);
        } else {
            applyLegacy(perf, state, aura, radius);
        }
        AuraManager.spawnAuraNotes(player, aura, radius);
        if (playing) chargePulse(level, player.getUUID(), state, player, stack, aura);
        if (freePlayNotes > 0 && !autoplay) state.lastActiveTick = gameTime;
    }

    /** NPC mobile pulse: goal-registered performers holding an IM instrument. */
    private static void tickPerformer(ServerLevel level, IAuraPerformer perf, long gameTime) {
        UUID id = perf.entity().getUUID();
        MobileAuraState state = STATES.computeIfAbsent(id, k -> new MobileAuraState());
        ItemStack stack = perf.instrumentStack();
        ResourceLocation instrumentId = stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (instrumentId == null || TemporaryPropFilter.isTemporaryProp(stack)
                || InstrumentDurability.isBroken(stack) || !perf.canPerformNow(level)) {
            handleIdle(level, id, state, gameTime, false);
            return;
        }
        AuraPreset aura = MobileInstrumentAuraMapping.resolveFor(level.getServer(), id, instrumentId);
        if (aura == null) {
            switchAura(level.getServer(), id, state, null, instrumentId);
            state.lastActiveTick = gameTime;
            return;
        }
        switchAura(level.getServer(), id, state, aura.id(), instrumentId);
        state.lastActiveTick = gameTime;
        int radius = resolveMobileRadius(aura);
        if (aura.isSpell()) {
            PerformanceSpellScheduler.onActivity(perf, PerformerTier.MOBILE, aura);
        } else {
            applyLegacy(perf, state, aura, radius);
        }
        AuraManager.spawnAuraNotes(perf.entity(), aura, radius);
        chargePulse(level, id, state, null, stack, aura);
    }

    private static void applyLegacy(IAuraPerformer perf, MobileAuraState state, AuraPreset aura, int radius) {
        TargetingProfile profile = aura.isOffensive() ? TargetingProfiles.mobileOffensive() : TargetingProfiles.mobilePositive();
        state.appliedIn = perf.entity().level().dimension();
        AuraApplicator.apply(perf, aura, radius, aura.getEffectiveDuration(), profile);
        state.lastTargetCount = EffectLedger.activeTargetCount(perf.entity().getUUID(), perf.entity().level().getGameTime());
    }

    /** Change the running aura; releases the previous aura's effects and spell session. */
    private static void switchAura(MinecraftServer server, UUID id, MobileAuraState state,
                                   @Nullable String auraId, ResourceLocation instrumentId) {
        boolean changed = !java.util.Objects.equals(auraId, state.activeAuraId)
                || (state.instrumentId != null && !state.instrumentId.equals(instrumentId));
        if (changed) {
            if (state.activeAuraId != null) {
                EffectLedger.release(server, id, null);
                PerformanceSpellScheduler.stopTier(id, PerformerTier.MOBILE, StopReason.AURA_CHANGED);
            }
            state.lastTargetCount = 0;
        }
        state.activeAuraId = auraId;
        state.instrumentId = instrumentId;
    }

    /** One polarity-aware durability charge for a verified pulse (also in practice mode, if configured). */
    private static void chargePulse(ServerLevel level, UUID id, MobileAuraState state, @Nullable ServerPlayer player,
                                    ItemStack stack, @Nullable AuraPreset aura) {
        if (TemporaryPropFilter.isTemporaryProp(stack)) return;
        if (!EIServerConfig.isDurabilityEnabledSafe()) return;
        if (aura == null && !EIServerConfig.safe(EIServerConfig.PRACTICE_MODE_WEARS_INSTRUMENT, Boolean.TRUE)) return;
        int cost = EIServerConfig.safe(EIServerConfig.DURABILITY_COST_PER_MOBILE_PULSE, 1);
        if (aura != null && aura.isOffensive()) cost *= EIServerConfig.safe(EIServerConfig.OFFENSIVE_DURABILITY_COST_MULT, 2);
        if (InstrumentDurability.damage(stack, cost, player)) {
            clearImmediate(level.getServer(), id, state);
            PerformanceSpellScheduler.stopTier(id, PerformerTier.MOBILE, StopReason.BROKEN);
        }
    }

    private static boolean isVerifiedFreePlay(MobileAuraState state, ResourceLocation instrumentId, long gameTime) {
        if (state.screenOpenInstrumentId == null || !state.screenOpenInstrumentId.equals(instrumentId)) return false;
        long window = 2L * EIServerConfig.safe(EIServerConfig.MOBILE_PULSE_INTERVAL_TICKS, 20) + 1;
        return GameClock.within(gameTime, state.lastVerifiedNoteTick, window + 1);
    }

    /** A free-play note reached the server for the IM screen the player has open (instrument held). */
    static void onVerifiedFreePlayNote(ServerPlayer player) {
        if (!ImmersiveMelodiesCompat.isAvailable()) return;
        MobileAuraState state = STATES.get(player.getUUID());
        if (state == null || state.screenOpenInstrumentId == null) return;
        if (resolveHeldStackFor(player, state.screenOpenInstrumentId) == null) return;
        long now = player.level().getGameTime();
        state.verifiedNotesSincePulse++;
        if (state.lastVerifiedNoteTick == now) return;
        state.lastVerifiedNoteTick = now;
        state.lastActiveTick = now;
        ACTIVE_MOBILE_MUSICIANS.add(player.getUUID());
    }

    /** Last verified free-play note tick for diagnostics ({@link GameClock#NEVER} = none). */
    public static long lastVerifiedFreePlayTick(UUID playerId) {
        MobileAuraState state = STATES.get(playerId);
        return state == null ? GameClock.NEVER : state.lastVerifiedNoteTick;
    }

    /** No playback this pulse: linger, then release effects (and leave the active set when nothing is open). */
    private static void handleIdle(ServerLevel level, UUID id, MobileAuraState state, long gameTime, boolean player) {
        int linger = EIServerConfig.safe(EIServerConfig.MOBILE_LINGER_TICKS, 60);
        if (GameClock.within(gameTime, state.lastActiveTick, linger)) return;
        if (state.activeAuraId != null || state.lastTargetCount > 0) {
            clearImmediate(level.getServer(), id, state);
        }
        if (player && state.screenOpenInstrumentId == null) ACTIVE_MOBILE_MUSICIANS.remove(id);
    }

    /** Immediate release (suppression, break, explicit clear). */
    private static void clearImmediate(MinecraftServer server, UUID id, MobileAuraState state) {
        if (state.activeAuraId != null || state.lastTargetCount > 0) {
            EffectLedger.release(server, id, null);
            PerformanceSpellScheduler.stopTier(id, PerformerTier.MOBILE, StopReason.CLOSED);
        } else {
            PerformanceSpellScheduler.stopTier(id, PerformerTier.MOBILE, StopReason.CLOSED);
        }
        state.activeAuraId = null;
        state.instrumentId = null;
        state.lastTargetCount = 0;
    }

    private static void retire(MinecraftServer server, UUID id) {
        MobileAuraState state = STATES.remove(id);
        if (state != null) clearImmediate(server, id, state);
        ACTIVE_MOBILE_MUSICIANS.remove(id);
        LAST_OPEN_PACKET_TICK.remove(id);
    }

    // --- Selection --------------------------------------------------------------------

    /** Player chose what an IM instrument does. Validated, persisted, always answered. */
    public static void selectMobile(ServerPlayer player, ResourceLocation instrumentId, AuraSelections.Choice choice) {
        MobileAuraState state = STATES.computeIfAbsent(player.getUUID(), id -> new MobileAuraState());
        long now = player.level().getGameTime();
        if (GameClock.within(now, state.lastSelectionTick, 5)) {
            sendSelection(player, instrumentId, true);
            return;
        }
        state.lastSelectionTick = now;
        if (choice.mode() == SelectionMode.EXPLICIT) {
            Map<String, SelectionRules.PresetView> views = AuraRegistry.presetViews();
            if (!SelectionRules.accepts(BuffTier.MOBILE, choice.auraId(),
                    MobileInstrumentAuraMapping.table().view(instrumentId), views, views.values())) {
                sendSelection(player, instrumentId, true);
                return;
            }
        }
        AuraSelections.get(player.getServer()).set(player.getUUID(), BuffTier.MOBILE, instrumentId, choice);
        sendSelection(player, instrumentId, false);
    }

    /** Re-send the authoritative mobile choice for an instrument (stale-revision recovery, login). */
    public static void resendSelection(ServerPlayer player, @Nullable ResourceLocation instrumentId) {
        if (instrumentId != null) sendSelection(player, instrumentId, false);
    }

    private static void sendSelection(ServerPlayer player, ResourceLocation instrumentId, boolean rejected) {
        AuraSelections.Choice stored = AuraSelections.get(player.getServer()).get(player.getUUID(), BuffTier.MOBILE, instrumentId);
        SelectionRules.Outcome out = AuraRegistry.resolveChoice(BuffTier.MOBILE, instrumentId, stored);
        EIPacketHandler.sendToPlayer(new SyncAuraSelectionS2CPacket(BuffTier.MOBILE, instrumentId, stored.mode(),
                out.auraId(), out.reason(), rejected, AuraRegistry.revision()), player);
        MobileAuraState state = STATES.get(player.getUUID());
        if (state != null) {
            state.lastSentAuraId = out.auraId();
            state.lastSentInstrument = instrumentId;
        }
    }

    private static void syncSelectionIfChanged(ServerPlayer player, MobileAuraState state, ResourceLocation instrumentId,
                                               @Nullable AuraPreset aura) {
        String id = aura == null ? null : aura.id();
        if (!instrumentId.equals(state.lastSentInstrument) || !java.util.Objects.equals(id, state.lastSentAuraId)) {
            sendSelection(player, instrumentId, false);
        }
    }

    // --- Screen lifecycle ---------------------------------------------------------------

    /** Client reported an IM screen opened (throttled; the instrument must be held). */
    public static void onScreenOpened(ServerPlayer player, ResourceLocation instrumentId) {
        long now = player.level().getGameTime();
        Long last = LAST_OPEN_PACKET_TICK.get(player.getUUID());
        if (GameClock.within(now, last == null ? GameClock.NEVER : last, 5)) return;
        LAST_OPEN_PACKET_TICK.put(player.getUUID(), now);
        if (resolveHeldStackFor(player, instrumentId) == null) {
            EffectiveInstrumentsMod.LOGGER.debug("Ignoring mobile screen-open for '{}' from {} — instrument not held",
                    instrumentId, player.getName().getString());
            return;
        }
        MobileAuraState state = STATES.computeIfAbsent(player.getUUID(), id -> new MobileAuraState());
        state.screenOpenInstrumentId = instrumentId;
        ACTIVE_MOBILE_MUSICIANS.add(player.getUUID());
        sendSelection(player, instrumentId, false);
    }

    /**
     * Client reported the IM screen closed. Never throttled and idempotent: it clears
     * the open-screen flag for the matching instrument at once. The musician stays in
     * the active set so the configured linger and the effect release still run.
     */
    public static void onScreenClosed(ServerPlayer player, ResourceLocation instrumentId) {
        LAST_OPEN_PACKET_TICK.remove(player.getUUID());
        MobileAuraState state = STATES.get(player.getUUID());
        if (state == null) return;
        if (instrumentId.equals(state.screenOpenInstrumentId)) {
            state.screenOpenInstrumentId = null;
            if (ImmersiveMelodiesCompat.findActivePlayingStack(player) == null) {
                PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.MOBILE, StopReason.CLOSED);
            }
        }
    }

    public static void onPlayerLogout(UUID playerId) {
        retire(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer(), playerId);
    }

    /** Death / dimension change / broken instrument: release now, keep nothing open. */
    public static void onExplicitClear(ServerPlayer player) {
        MobileAuraState state = STATES.get(player.getUUID());
        if (state == null) return;
        state.screenOpenInstrumentId = null;
        clearImmediate(player.getServer(), player.getUUID(), state);
    }

    /** Master switch off: release every mobile performer. */
    public static void releaseAll(MinecraftServer server) {
        for (Map.Entry<UUID, MobileAuraState> e : STATES.entrySet()) clearImmediate(server, e.getKey(), e.getValue());
    }

    /** Server stopped. */
    public static void clearForServerStop() {
        STATES.clear();
        LAST_OPEN_PACKET_TICK.clear();
        ACTIVE_MOBILE_MUSICIANS.clear();
        ACTIVE_MOBILE_NPCS.clear();
        LAST_DISCOVERY.clear();
    }

    /** Adapter API: an NPC performer entered a mobile performance in its current level. */
    public static void registerActiveMobileNpc(UUID entityId) {
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(entityId) != null) {
                registerActiveMobileNpc(entityId, level.dimension());
                return;
            }
        }
    }

    public static void registerActiveMobileNpc(UUID entityId, ResourceKey<Level> dimension) {
        ACTIVE_MOBILE_NPCS.put(entityId, dimension);
    }

    public static void unregisterActiveMobileNpc(UUID entityId) {
        ACTIVE_MOBILE_NPCS.remove(entityId);
        retire(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer(), entityId);
        PerformanceSpellScheduler.stop(entityId, StopReason.CLOSED);
    }

    public static java.util.Set<UUID> activeMobileNpcIds() {
        return java.util.Set.copyOf(ACTIVE_MOBILE_NPCS.keySet());
    }

    public static boolean isMobileNpcActive(UUID entityId) {
        return ACTIVE_MOBILE_NPCS.containsKey(entityId);
    }

    // --- Helpers -----------------------------------------------------------------------

    /** The held stack for an instrument id, main hand first. */
    @Nullable
    static ItemStack resolveHeldStackFor(ServerPlayer player, @Nullable ResourceLocation instrumentId) {
        if (instrumentId == null) return null;
        for (ItemStack stack : player.getHandSlots()) {
            if (stack.isEmpty() || TemporaryPropFilter.isTemporaryProp(stack)) continue;
            if (instrumentId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return stack;
        }
        return null;
    }

    /** Preset radius capped at {@value #MOBILE_RADIUS_CAP}, or the mobile default. */
    static int resolveMobileRadius(AuraPreset aura) {
        int override = aura.radiusOverride();
        if (override >= 0) return Math.min(override, MOBILE_RADIUS_CAP);
        return EIServerConfig.safe(EIServerConfig.MOBILE_DEFAULT_RADIUS, 8);
    }

    // --- Views ---------------------------------------------------------------------------

    /** Read-only view of a performer's mobile state (status command, API, indicator). */
    @Nullable
    public static MobileStateView getView(UUID playerId) {
        MobileAuraState state = STATES.get(playerId);
        if (state == null || state.activeAuraId == null) return null;
        return new MobileStateView(state.instrumentId, state.activeAuraId, state.lastTargetCount);
    }

    /** Fuller view for the status indicator. */
    @Nullable
    public static Status status(UUID id) {
        MobileAuraState s = STATES.get(id);
        if (s == null) return null;
        return new Status(s.instrumentId != null ? s.instrumentId : s.screenOpenInstrumentId, s.activeAuraId,
                s.lastTargetCount, s.suppressed, s.screenOpenInstrumentId != null, s.lastVerifiedNoteTick, s.lastActiveTick);
    }

    public record Status(@Nullable ResourceLocation instrumentId, @Nullable String auraId, int targets,
                         boolean suppressed, boolean screenOpen, long lastNoteTick, long lastActiveTick) {}

    public record MobileStateView(@Nullable ResourceLocation instrumentId, String auraId, int affectedTargetCount) {}

    private ImmersiveMelodiesAuraHandler() {}
}

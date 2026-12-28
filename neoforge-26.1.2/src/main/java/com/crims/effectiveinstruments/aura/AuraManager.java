package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.melody.ActivationPolicy;
import com.crims.effectiveinstruments.melody.NoteIdentityCapability;
import com.crims.effectiveinstruments.melody.NpcPatternPolicy;
import com.crims.effectiveinstruments.melody.OrderPatternMatcher;
import com.crims.effectiveinstruments.melody.PatternLatchScope;
import com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns;
import com.crims.effectiveinstruments.melody.UnverifiedBackendPolicy;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Stationary-tier performance state, 1.8.0 note-order recognition, and aura
 * application for players and NPC performers.
 *
 * <p>Server thread only.
 */
public class AuraManager {

    private static final Map<UUID, PlayerAuraState> STATES = new HashMap<>();
    private static final Set<UUID> ACTIVE = new HashSet<>();
    /** Whether the master switch was on at the previous tick (transition cleanup). */
    private static boolean wasEnabled = true;
    private static long sessionGenCounter = 1L;

    /** Per-performer stationary state. */
    public static class PlayerAuraState {
        @Nullable InstrumentSession session;
        SelectionMode mode = SelectionMode.DEFAULT;
        @Nullable String explicitAuraId;
        /** Saved/default choice resolved against the mapping (target aura in {@code SELECTED_PATTERN}). */
        @Nullable String resolvedSavedAuraId;
        /** Resolved aura id that is currently authorized to run, or {@code null} (Off / waiting for pattern / none). */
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

        // 1.8.0: session generation, identical-stack swap detection, and note-order recognition.
        long sessionGeneration = ++sessionGenCounter;
        long configuredCatalogRevision = -1L;
        @Nullable ItemStack boundStackRef;
        int boundHotbarSlot = -1;
        final OrderPatternMatcher patternMatcher = new OrderPatternMatcher();
        @Nullable String patternAuthorizedAuraId;
        boolean perInvocationSpellPending = false;
        boolean unverifiedBlocked = false;
        long lastPatternNoteTick = GameClock.NEVER;

        /** The aura that currently runs (resolved against the registry), or {@code null}. */
        @Nullable
        public AuraPreset getSelectedAura() {
            return activeAuraId == null ? null : AuraRegistry.getById(activeAuraId).orElse(null);
        }

        @Nullable
        public String getActiveAuraId() {
            return activeAuraId;
        }

        /** Target aura resolved from stored Default/Explicit preference (even while waiting for pattern). */
        @Nullable
        public String getResolvedSavedAuraId() {
            return resolvedSavedAuraId;
        }

        /** Aura id displayed as chosen in the selector UI (running session aura, or prepared target aura). */
        @Nullable
        public String getDisplayedChoiceAuraId() {
            if (mode == SelectionMode.OFF) return null;
            return activeAuraId != null ? activeAuraId : resolvedSavedAuraId;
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

        public long getSessionGeneration() {
            return sessionGeneration;
        }

        public boolean isUnverifiedBlocked() {
            return unverifiedBlocked;
        }

        @Nullable
        public String getPatternAuthorizedAuraId() {
            return patternAuthorizedAuraId;
        }

        public int patternMatchedCount(long now) {
            return patternMatcher.matchedCount(now);
        }

        public int patternExpectedLength(long now) {
            return patternMatcher.expectedLength(now);
        }

        @Nullable
        public String patternExpectedAuraId(long now) {
            return patternMatcher.expectedAuraId(now);
        }

        public long lastPatternNoteTick() {
            return lastPatternNoteTick;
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
            if (patternAuthorizedAuraId != null) {
                return GameClock.within(now, window.lastNote(), noteWindow());
            }
            return window.isActive(now, noteWindow(), thresholdWindow(), thresholdMin());
        }

        /** Playing (notes within the window), regardless of whether an aura is selected. */
        public boolean isPlaying(long now) {
            if (patternAuthorizedAuraId != null) {
                return GameClock.within(now, window.lastNote(), noteWindow());
            }
            return window.isActive(now, noteWindow(), thresholdWindow(), thresholdMin());
        }

        void bumpGenerationAndResetPattern() {
            this.sessionGeneration = ++sessionGenCounter;
            this.configuredCatalogRevision = -1L;
            this.patternMatcher.resetProgress();
            this.patternAuthorizedAuraId = null;
            this.perInvocationSpellPending = false;
            this.unverifiedBlocked = false;
            this.lastPatternNoteTick = GameClock.NEVER;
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
        if (session != null) {
            ItemStack held = (!session.isPlaced() && session.hand() != null) ? player.getItemInHand(session.hand()) : null;
            bindSession(player, state, session, held, session.hand());
        }
    }

    /** Pre-1.7.0 signature (no session details). */
    public static void onInstrumentOpen(Player player) {
        if (player instanceof ServerPlayer sp) onInstrumentOpen(sp, null);
    }

    /**
     * 1.8.0: ensure the performer's stationary session matches {@code session} and
     * detect identical-item stack/hotbar swaps on held instruments.
     */
    public static void ensureStationarySession(ServerPlayer player, InstrumentSession session,
                                               @Nullable ItemStack playedStack, @Nullable InteractionHand playedHand) {
        PlayerAuraState state = getOrCreate(player.getUUID());
        state.instrumentOpen = true;
        ACTIVE.add(player.getUUID());
        if (state.session == null || !(state.session.sameAs(session) || state.session.refinedBy(session))) {
            bindSession(player, state, session, playedStack, playedHand);
            return;
        }
        if (state.session.refinedBy(session)) {
            bindSession(player, state, session, playedStack, playedHand);
            return;
        }
        // Same session key: check whether the player swapped hotbar slots or replaced the held stack
        // with a different ItemStack instance of the exact same item ID.
        if (!session.isPlaced() && playedStack != null) {
            int slot = playedHand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : -1;
            if (state.boundStackRef != null && (playedStack != state.boundStackRef || slot != state.boundHotbarSlot)) {
                releaseEffects(player.level().getServer(), player.getUUID(), state);
                PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.STATIONARY, StopReason.CLOSED);
                state.window.reset();
                state.lastImmediateApplyTick = GameClock.NEVER;
                state.bumpGenerationAndResetPattern();
                state.boundStackRef = playedStack;
                state.boundHotbarSlot = slot;
                resolve(player, state);
                sendSelection(player, state, false);
                return;
            }
            state.boundStackRef = playedStack;
            state.boundHotbarSlot = slot;
        }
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
            bindSession(player, state, new InstrumentSession(instrumentId, null, null, player.level().dimension()), null, null);
            return;
        }
        if (s.isPlaced() && !s.instrumentId().equals(instrumentId)) {
            bindSession(player, state, new InstrumentSession(instrumentId, null, s.blockPos(), s.dimension()), null, null);
            return;
        }
        sendSelection(player, state, false);
    }

    static void bindSession(ServerPlayer player, PlayerAuraState state, InstrumentSession session,
                            @Nullable ItemStack heldStack, @Nullable InteractionHand hand) {
        if (state.session != null && state.session.refinedBy(session)) {
            state.session = session;
            if (!session.isPlaced() && heldStack != null) {
                state.boundStackRef = heldStack;
                state.boundHotbarSlot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : -1;
            }
            return;
        }
        if (state.session != null && state.session.sameAs(session)) {
            if (!session.isPlaced() && heldStack != null && state.boundStackRef != null) {
                int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : -1;
                if (heldStack != state.boundStackRef || slot != state.boundHotbarSlot) {
                    releaseEffects(player.level().getServer(), player.getUUID(), state);
                    PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.STATIONARY, StopReason.CLOSED);
                    state.window.reset();
                    state.lastImmediateApplyTick = GameClock.NEVER;
                    state.bumpGenerationAndResetPattern();
                }
            }
            if (!session.isPlaced() && heldStack != null) {
                state.boundStackRef = heldStack;
                state.boundHotbarSlot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : -1;
            }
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
        state.boundStackRef = (!session.isPlaced() && heldStack != null) ? heldStack : null;
        state.boundHotbarSlot = (!session.isPlaced() && hand == InteractionHand.MAIN_HAND)
                ? player.getInventory().getSelectedSlot() : -1;
        state.bumpGenerationAndResetPattern();
        AuraSelections.Choice choice = AuraSelections.get(player.level().getServer())
                .get(player.getUUID(), BuffTier.STATIONARY, session.instrumentId());
        state.mode = choice.mode();
        state.explicitAuraId = choice.auraId();
        resolve(player, state);
        sendSelection(player, state, false);
    }

    /** Re-resolve the stored choice against the published registry. Returns true when the active aura changed. */
    static boolean resolve(@Nullable ServerPlayer player, PlayerAuraState state) {
        return resolve(player == null ? null : player.getUUID(), player, state, player != null);
    }

    static boolean resolve(@Nullable UUID id, @Nullable ServerPlayer player, PlayerAuraState state, boolean isPlayerPerformer) {
        Identifier instrument = state.session == null ? null : state.session.instrumentId();
        SelectionRules.Outcome out = AuraRegistry.resolveChoice(BuffTier.STATIONARY, instrument,
                new AuraSelections.Choice(state.mode, state.explicitAuraId));
        state.resolvedSavedAuraId = out.auraId();
        state.reason = out.reason();

        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, instrument);
        boolean enforcePattern = patCfg.requiresPattern()
                && (isPlayerPerformer || EIServerConfig.npcPatternPolicySafe() != NpcPatternPolicy.LEGACY_AUTOMATIC);

        String nextActive;
        if (state.mode == SelectionMode.OFF) {
            nextActive = null;
            state.patternAuthorizedAuraId = null;
            state.perInvocationSpellPending = false;
            state.patternMatcher.resetProgress();
        } else if (!enforcePattern) {
            nextActive = out.auraId();
            state.patternAuthorizedAuraId = null;
            state.perInvocationSpellPending = false;
        } else {
            // Pattern required: direct selection prepares resolvedSavedAuraId but never grants
            // authorization on its own. Keep existing session authorization only if still valid.
            String auth = state.patternAuthorizedAuraId;
            Map<String, List<String>> runnable = AuraRegistry.runnablePatternsForSession(
                    BuffTier.STATIONARY, instrument, state.resolvedSavedAuraId);
            boolean authStillValid = auth != null && runnable.containsKey(auth)
                    && (patCfg.policy() == ActivationPolicy.PATTERN_SELECTS_AURA
                            || Objects.equals(auth, state.resolvedSavedAuraId));
            if (!authStillValid) {
                state.patternAuthorizedAuraId = null;
                state.perInvocationSpellPending = false;
            }
            nextActive = state.patternAuthorizedAuraId;
        }

        boolean changed = !Objects.equals(nextActive, state.activeAuraId);
        if (changed && state.activeAuraId != null) {
            MinecraftServer server = player != null ? player.level().getServer() : ServerLifecycleHooks.getCurrentServer();
            if (id != null) releaseEffects(server, id, state);
        }
        state.activeAuraId = nextActive;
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
            bindSession(player, state, new InstrumentSession(instrumentId, null, null, player.level().dimension()), null, null);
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
        // Deliberate selection change clears temporary pattern-selected override so the player's
        // newly chosen mode (Off, Default, or a specific target aura) takes effect cleanly.
        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, state.session.instrumentId());
        if (patCfg.requiresPattern()) {
            state.patternAuthorizedAuraId = null;
            state.perInvocationSpellPending = false;
            state.patternMatcher.resetProgress();
            state.window.reset();
        }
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
        state.resolvedSavedAuraId = preset.id();
        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, state.getCurrentInstrumentId());
        if (patCfg.requiresPattern()) {
            if (!Objects.equals(state.patternAuthorizedAuraId, preset.id())) {
                releaseEffects(player.level().getServer(), player.getUUID(), state);
                state.patternAuthorizedAuraId = null;
                state.activeAuraId = null;
                state.patternMatcher.resetProgress();
            }
        } else {
            if (!Objects.equals(state.activeAuraId, preset.id())) {
                releaseEffects(player.level().getServer(), player.getUUID(), state);
            }
            state.activeAuraId = preset.id();
        }
        state.reason = SelectionRules.Reason.EXPLICIT;
    }

    /** Legacy: clear the running aura (it resolves again on the next session). */
    public static void clearAuraSelection(ServerPlayer player) {
        PlayerAuraState state = STATES.get(player.getUUID());
        if (state == null) return;
        releaseEffects(player.level().getServer(), player.getUUID(), state);
        state.activeAuraId = null;
        state.patternAuthorizedAuraId = null;
        state.perInvocationSpellPending = false;
        state.patternMatcher.resetProgress();
    }

    static void sendSelection(ServerPlayer player, PlayerAuraState state, boolean rejected) {
        Identifier instrument = state.session == null ? null : state.session.instrumentId();
        EIPacketHandler.sendToPlayer(new SyncAuraSelectionS2CPacket(BuffTier.STATIONARY, instrument, state.mode,
                state.getDisplayedChoiceAuraId(), state.reason, rejected, AuraRegistry.revision()), player);
    }

    // --- Notes & 1.8.0 Pattern Recognition -------------------------------------

    /**
     * 1.8.0: process a stationary player note through either legacy activity or the
     * configured note-order invocation matcher.
     *
     * @return the resolved aura governing durability polarity on this note, or {@code null}
     */
    @Nullable
    public static AuraPreset processPlayerNote(ServerPlayer player, NoteIdentityCapability capability,
                                               @Nullable String canonicalNote) {
        PlayerAuraState state = getOrCreate(player.getUUID());
        long now = player.level().getGameTime();
        Identifier instrument = state.getCurrentInstrumentId();
        ACTIVE.add(player.getUUID());

        if (state.mode == SelectionMode.OFF) {
            state.unverifiedBlocked = false;
            state.patternAuthorizedAuraId = null;
            state.perInvocationSpellPending = false;
            state.patternMatcher.resetProgress();
            state.activeAuraId = null;
            state.window.record(now, thresholdWindow());
            return null;
        }

        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, instrument);
        if (!patCfg.requiresPattern()) {
            state.unverifiedBlocked = false;
            if (state.activeAuraId == null) resolve(player, state);
            onNotePlayed(player);
            applyAuraNow(player);
            return state.getSelectedAura();
        }

        // Pattern-required policy (SELECTED_PATTERN or PATTERN_SELECTS_AURA).
        return stepPatternNote(new PlayerPerformer(player, PerformerTier.STATIONARY), player, state,
                instrument, patCfg, capability, canonicalNote, now);
    }

    /** 1.8.0: process a verified NPC note-emitter event. */
    @Nullable
    public static AuraPreset processNpcNote(IAuraPerformer performer, ItemStack stack, Identifier itemId,
                                            NoteIdentityCapability capability, @Nullable String canonicalNote) {
        LivingEntity entity = performer.entity();
        PlayerAuraState state = getOrCreate(entity.getUUID());
        long now = entity.level().getGameTime();
        ACTIVE.add(entity.getUUID());
        bindNpcInstrument(performer, state, stack, itemId);
        if (state.mode == SelectionMode.OFF) return null;

        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, itemId);
        NpcPatternPolicy npcPolicy = EIServerConfig.npcPatternPolicySafe();
        if (!patCfg.requiresPattern() || npcPolicy == NpcPatternPolicy.LEGACY_AUTOMATIC) {
            state.window.record(now, thresholdWindow());
            applyAuraNow(performer);
            return state.getSelectedAura();
        }
        if (npcPolicy == NpcPatternPolicy.QUIET_WHEN_REQUIRED) {
            return null;
        }
        return stepPatternNote(performer, null, state, itemId, patCfg, capability, canonicalNote, now);
    }

    @Nullable
    private static AuraPreset stepPatternNote(IAuraPerformer performer, @Nullable ServerPlayer player,
                                              PlayerAuraState state, @Nullable Identifier instrument,
                                              ResolvedInstrumentPatterns patCfg,
                                              NoteIdentityCapability capability,
                                              @Nullable String canonicalNote, long now) {
        UUID id = performer.entity().getUUID();
        MinecraftServer server = performer.entity().level().getServer();

        // Unverified / activity-only path handling.
        if (capability != NoteIdentityCapability.NOTE_IDENTITY_VERIFIED || canonicalNote == null) {
            if (patCfg.unverifiedFallback() == UnverifiedBackendPolicy.LEGACY_FALLBACK
                    && (!performer.isPlayer() ? EIServerConfig.npcPatternPolicySafe() == NpcPatternPolicy.LEGACY_AUTOMATIC : true)) {
                state.unverifiedBlocked = false;
                if (!Objects.equals(state.activeAuraId, state.resolvedSavedAuraId)) {
                    if (state.activeAuraId != null) {
                        releaseEffects(server, id, state);
                        PerformanceSpellScheduler.stopTier(id, PerformerTier.STATIONARY, StopReason.AURA_CHANGED);
                    }
                    state.activeAuraId = state.resolvedSavedAuraId;
                }
                state.window.record(now, thresholdWindow());
                applyAuraNow(performer);
                return state.getSelectedAura();
            }
            state.unverifiedBlocked = true;
            state.lastPatternNoteTick = now;
            if (state.patternAuthorizedAuraId == null && state.activeAuraId != null) {
                releaseEffects(server, id, state);
                state.activeAuraId = null;
            }
            return null;
        }

        state.unverifiedBlocked = false;
        // Expire old SESSION-latched authorization if ordinary noteWindowTicks elapsed since last note.
        if (state.patternAuthorizedAuraId != null && !state.perInvocationSpellPending
                && !GameClock.within(now, state.window.lastNote(), noteWindow())) {
            releaseEffects(server, id, state);
            PerformanceSpellScheduler.stopTier(id, PerformerTier.STATIONARY, StopReason.SILENCE);
            state.patternAuthorizedAuraId = null;
            state.activeAuraId = null;
        }

        syncPatternMatcher(state, instrument, patCfg);
        OrderPatternMatcher.StepOutcome outcome = state.patternMatcher.step(
                state.sessionGeneration, canonicalNote, false, now);
        state.lastPatternNoteTick = now;

        if (outcome.isMatch()) {
            String matchedId = outcome.matchedAuraId();
            AuraPreset matchedPreset = matchedId == null ? null : AuraRegistry.getById(matchedId).orElse(null);
            if (matchedPreset == null || !matchedPreset.enabled()) {
                return null;
            }
            boolean switching = state.activeAuraId != null && !state.activeAuraId.equals(matchedId);
            if (switching) {
                releaseEffects(server, id, state);
                PerformanceSpellScheduler.stopTier(id, PerformerTier.STATIONARY, StopReason.AURA_CHANGED);
                state.lastImmediateApplyTick = GameClock.NEVER;
            }
            state.patternAuthorizedAuraId = matchedId;
            state.activeAuraId = matchedId;
            state.window.record(now, thresholdWindow());
            if (player != null && patCfg.policy() == ActivationPolicy.PATTERN_SELECTS_AURA) {
                sendSelection(player, state, false);
            }

            if (patCfg.latchScope() == PatternLatchScope.PER_INVOCATION) {
                if (matchedPreset.isSpell()) {
                    state.perInvocationSpellPending = true;
                    applyAuraNow(performer);
                } else {
                    state.perInvocationSpellPending = false;
                    state.lastImmediateApplyTick = GameClock.NEVER;
                    applyAuraNow(performer);
                    spawnAuraNotes(performer.entity(), matchedPreset,
                            AuraApplicator.effectiveRadius(performer, matchedPreset.getEffectiveRadius()));
                    // Single legacy pulse complete: require pattern again for next pulse.
                    state.patternAuthorizedAuraId = null;
                    state.activeAuraId = null;
                    state.window.reset();
                }
                return matchedPreset;
            }

            state.perInvocationSpellPending = false;
            applyAuraNow(performer);
            return matchedPreset;
        }

        // Non-matching note: if already authorized in this live SESSION (or keeping a PER_INVOCATION
        // spell warm during warmup), refresh the activity window; otherwise stay pending with no aura.
        if (state.patternAuthorizedAuraId != null
                && (patCfg.latchScope() == PatternLatchScope.SESSION || state.perInvocationSpellPending)) {
            state.activeAuraId = state.patternAuthorizedAuraId;
            state.window.record(now, thresholdWindow());
            applyAuraNow(performer);
            return state.getSelectedAura();
        }

        state.activeAuraId = null;
        return null;
    }

    private static void syncPatternMatcher(PlayerAuraState state, @Nullable Identifier instrument,
                                           ResolvedInstrumentPatterns patCfg) {
        long rev = AuraRegistry.revision();
        int resetTicks = EIServerConfig.patternInactivityResetTicksSafe();
        Map<String, List<String>> runnable = AuraRegistry.runnablePatternsForSession(
                BuffTier.STATIONARY, instrument, state.resolvedSavedAuraId);
        if (state.configuredCatalogRevision != rev
                || state.patternMatcher.sessionGeneration() != state.sessionGeneration
                || state.patternMatcher.policy() != patCfg.policy()
                || state.patternMatcher.domain() != patCfg.domain()) {
            state.configuredCatalogRevision = rev;
            state.patternMatcher.configure(state.sessionGeneration, patCfg.policy(), patCfg.domain(),
                    state.resolvedSavedAuraId, runnable, resetTicks);
        } else if (patCfg.policy() == ActivationPolicy.SELECTED_PATTERN) {
            if (!Objects.equals(state.patternMatcher.selectedAuraId(), state.resolvedSavedAuraId)) {
                state.patternMatcher.configure(state.sessionGeneration, patCfg.policy(), patCfg.domain(),
                        state.resolvedSavedAuraId, runnable, resetTicks);
            } else {
                state.patternMatcher.updateSelectedAura(state.resolvedSavedAuraId, resetTicks);
            }
        }
    }

    /** Called by {@link PerformanceSpellScheduler} after a stationary spell commit settles. */
    public static void onSpellInvocationCommitted(UUID performerId) {
        PlayerAuraState state = STATES.get(performerId);
        if (state == null || !state.perInvocationSpellPending) return;
        state.perInvocationSpellPending = false;
        state.patternAuthorizedAuraId = null;
        state.activeAuraId = null;
        state.window.reset();
    }

    /** Legacy activity-only note recording (API callers). */
    public static void onNotePlayed(ServerPlayer player) {
        PlayerAuraState state = getOrCreate(player.getUUID());
        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(
                BuffTier.STATIONARY, state.getCurrentInstrumentId());
        if (patCfg.requiresPattern()) {
            processPlayerNote(player, NoteIdentityCapability.ACTIVITY_ONLY, null);
            return;
        }
        onNotePlayed((IAuraPerformer) new PlayerPerformer(player, PerformerTier.STATIONARY));
    }

    /**
     * Record one played note on an activity-authorized path.
     */
    public static void onNotePlayed(IAuraPerformer performer) {
        LivingEntity entity = performer.entity();
        PlayerAuraState state = getOrCreate(entity.getUUID());
        if (!performer.isPlayer()) {
            ItemStack stack = performer.instrumentStack();
            Identifier itemId = stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId != null) {
                ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, itemId);
                if (patCfg.requiresPattern() && EIServerConfig.npcPatternPolicySafe() != NpcPatternPolicy.LEGACY_AUTOMATIC) {
                    return;
                }
                bindNpcInstrument(performer, state, stack, itemId);
            }
        }
        state.window.record(entity.level().getGameTime(), thresholdWindow());
        ACTIVE.add(entity.getUUID());
    }

    /** NPC performers: bind the held instrument and resolve their (companion) choice or the default. */
    private static void bindNpcInstrument(IAuraPerformer performer, PlayerAuraState state,
                                          ItemStack stack, Identifier itemId) {
        LivingEntity entity = performer.entity();
        InstrumentSession session = new InstrumentSession(itemId, performer.instrumentHand(), null, entity.level().dimension());
        if (state.session != null && state.session.sameAs(session) && state.boundStackRef == stack && state.resolvedSavedAuraId != null) {
            return;
        }
        if (state.session != null && (!state.session.sameAs(session) || state.boundStackRef != stack)) {
            releaseEffects(entity.level().getServer(), entity.getUUID(), state);
            state.window.reset();
            state.bumpGenerationAndResetPattern();
        }
        state.session = session;
        state.boundStackRef = stack;
        AuraSelections.Choice choice = AuraSelections.get(entity.level().getServer())
                .get(entity.getUUID(), BuffTier.STATIONARY, itemId);
        state.mode = choice.mode();
        state.explicitAuraId = choice.auraId();
        resolve(entity.getUUID(), null, state, false);
    }

    /**
     * Apply the running aura to nearby targets now (per note).
     */
    public static void applyAuraNow(ServerPlayer player) {
        applyAuraNow((IAuraPerformer) new PlayerPerformer(player, PerformerTier.STATIONARY));
    }

    public static void applyAuraNow(IAuraPerformer performer) {
        if (!EIServerConfig.aurasEnabledSafe()) return;
        LivingEntity entity = performer.entity();
        PlayerAuraState state = STATES.get(entity.getUUID());
        if (state == null) return;
        if (state.activeAuraId == null && !performer.isPlayer()) {
            ItemStack stack = performer.instrumentStack();
            Identifier itemId = stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId != null) bindNpcInstrument(performer, state, stack, itemId);
        }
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
            state.boundStackRef = null;
            state.boundHotbarSlot = -1;
            state.activeAuraId = null;
            state.resolvedSavedAuraId = null;
            state.window.reset();
            state.lastImmediateApplyTick = GameClock.NEVER;
            state.bumpGenerationAndResetPattern();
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
     * Registry republished (reload, provider refresh, operator edit, seed reroll):
     * invalidate stale pattern authorizations/progress, re-resolve every performer's
     * choice against the new data, and resync players.
     */
    public static void reconcileAll(MinecraftServer server) {
        for (Map.Entry<UUID, PlayerAuraState> e : STATES.entrySet()) {
            PlayerAuraState state = e.getValue();
            if (state.session == null) continue;
            // Catalog/mapping generation changed: clear partial recognition and stale pattern unlock.
            state.bumpGenerationAndResetPattern();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player != null) {
                AuraSelections.Choice choice = AuraSelections.get(server)
                        .get(player.getUUID(), BuffTier.STATIONARY, state.session.instrumentId());
                state.mode = choice.mode();
                state.explicitAuraId = choice.auraId();
                if (resolve(player, state)) {
                    PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.STATIONARY, StopReason.RELOAD);
                    state.lastImmediateApplyTick = GameClock.NEVER;
                }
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
            if (!validatePlacedSession(player, state) || !validateHeldSession(player, state)) {
                onInstrumentClose(player);
                continue;
            }
            boolean active = state.isActive(gameTime);
            if (!active) {
                if (state.patternAuthorizedAuraId != null && !state.perInvocationSpellPending) {
                    // Session authorization expired after ordinary inactivity: require pattern again.
                    state.patternAuthorizedAuraId = null;
                    ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(
                            BuffTier.STATIONARY, state.getCurrentInstrumentId());
                    if (patCfg.requiresPattern()) {
                        state.activeAuraId = null;
                    }
                }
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

    /** A held-instrument session invalidates if the bound stack was dropped, moved, or swapped. */
    private static boolean validateHeldSession(ServerPlayer player, PlayerAuraState state) {
        InstrumentSession s = state.session;
        if (s == null || s.isPlaced()) return true;
        if (s.hand() != null) {
            ItemStack inHand = player.getItemInHand(s.hand());
            if (inHand.isEmpty() || !s.instrumentId().equals(BuiltInRegistries.ITEM.getKey(inHand.getItem()))) {
                return false;
            }
            int slot = s.hand() == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : -1;
            if (state.boundStackRef != null && (inHand != state.boundStackRef || slot != state.boundHotbarSlot)) {
                return false;
            }
        }
        return true;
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
            e.getValue().bumpGenerationAndResetPattern();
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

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
import com.crims.effectiveinstruments.melody.ActivationPolicy;
import com.crims.effectiveinstruments.melody.NpcPatternPolicy;
import com.crims.effectiveinstruments.melody.OrderPatternMatcher;
import com.crims.effectiveinstruments.melody.PatternLatchScope;
import com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns;
import com.crims.effectiveinstruments.melody.UnverifiedBackendPolicy;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SyncAuraSelectionS2CPacket;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.PlayerPerformer;
import com.crims.effectiveinstruments.performer.ai.CompanionSettings;
import com.crims.effectiveinstruments.performer.ai.GoalInstaller;
import com.crims.effectiveinstruments.performer.ai.PerformanceAdmission;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.StopReason;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mobile tier (Immersive Melodies) pulse loop and 1.8.0 note-order recognition for
 * players and NPC performers.
 *
 * <p>Server thread only.
 */
public final class ImmersiveMelodiesAuraHandler {

    /** Upper bound of a mobile preset's own radius (matches the published build). */
    static final int MOBILE_RADIUS_CAP = 32;
    private static final int DISCOVERY_PULSE_INTERVAL = 4;

    private static final Map<UUID, MobileAuraState> STATES = new HashMap<>();
    private static final Map<UUID, Long> LAST_OPEN_PACKET_TICK = new HashMap<>();
    private static final Set<UUID> ACTIVE_MOBILE_MUSICIANS = ConcurrentHashMap.newKeySet();
    /** NPC performer -> dimension it registered in. */
    private static final Map<UUID, ResourceKey<Level>> ACTIVE_MOBILE_NPCS = new ConcurrentHashMap<>();
    /** Subset of {@link #ACTIVE_MOBILE_NPCS} admitted via Brain/autoplay discovery rather than PlayInstrumentGoal. */
    private static final Set<UUID> DISCOVERED_BRAIN_NPCS = ConcurrentHashMap.newKeySet();
    private static final Map<ResourceKey<Level>, Long> LAST_DISCOVERY = new HashMap<>();
    private static long mobileSessionGenCounter = 1L;

    private record BoundHandStack(ResourceLocation instrumentId, InteractionHand hand, int hotbarSlot, ItemStack stack) {}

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

        // 1.8.0: exact stack/hand session binding + note-order invocation state.
        long sessionGeneration = ++mobileSessionGenCounter;
        long configuredCatalogRevision = -1L;
        @Nullable InteractionHand boundHand;
        int boundHotbarSlot = -1;
        @Nullable ItemStack boundStackRef;
        @Nullable String activeMelodyId;
        final OrderPatternMatcher patternMatcher = new OrderPatternMatcher();
        @Nullable String patternAuthorizedAuraId;
        boolean perInvocationPulsePending = false;
        boolean perInvocationSpellPending = false;
        boolean unverifiedBlocked = false;
        long lastPatternNoteTick = GameClock.NEVER;

        void bumpGenerationAndResetPattern() {
            this.sessionGeneration = ++mobileSessionGenCounter;
            this.configuredCatalogRevision = -1L;
            this.patternMatcher.resetProgress();
            this.patternAuthorizedAuraId = null;
            this.perInvocationPulsePending = false;
            this.perInvocationSpellPending = false;
            this.unverifiedBlocked = false;
            this.lastPatternNoteTick = GameClock.NEVER;
        }

        int patternMatchedCount(long now) {
            return patternMatcher.matchedCount(now);
        }

        int patternExpectedLength(long now) {
            return patternMatcher.expectedLength(now);
        }

        @Nullable
        String patternExpectedAuraId(long now) {
            return patternMatcher.expectedAuraId(now);
        }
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
            // Bounded discovery of Brain-driven NPC hosts (e.g. Touhou Little Maid's native
            // Melodies Brain task) that hold an actively playing IM instrument without ticking goalSelector.
            discoverBrainMobileNpcs(level, gameTime);
        }

        for (Map.Entry<UUID, ResourceKey<Level>> e : List.copyOf(ACTIVE_MOBILE_NPCS.entrySet())) {
            if (!e.getValue().equals(level.dimension())) continue;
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

    private static void discoverBrainMobileNpcs(ServerLevel level, long gameTime) {
        if (!EIServerConfig.safe(EIServerConfig.NPCS_ENABLED, Boolean.TRUE)
                || !EIServerConfig.safe(EIServerConfig.NPCS_ALLOW_PERFORMERS, Boolean.TRUE)) {
            return;
        }
        Set<UUID> knownHosts = GoalInstaller.knownHostIds();
        if (knownHosts.isEmpty()) return;
        for (UUID hostId : knownHosts) {
            if (ACTIVE_MOBILE_NPCS.containsKey(hostId)) continue;
            Entity entity = level.getEntity(hostId);
            if (!(entity instanceof LivingEntity living) || !living.isAlive()) continue;
            if (CompanionSettings.get(level.getServer()).mode(hostId) == CompanionSettings.Mode.QUIET) continue;
            ImmersiveMelodiesCompat.HeldInstrument held = ImmersiveMelodiesCompat.findActivePlayingStack(living);
            if (held == null || InstrumentDurability.isBroken(held.stack())) continue;
            ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.MOBILE, held.instrumentId());
            if (patCfg.requiresPattern() && EIServerConfig.npcPatternPolicySafe() != NpcPatternPolicy.LEGACY_AUTOMATIC) {
                continue;
            }
            IAuraPerformer perf = PerformerRegistry.wrap(living, PerformerTier.MOBILE).orElse(null);
            if (perf == null || !perf.canPerformNow(level)) continue;
            PerformanceAdmission.Slot slot = new PerformanceAdmission.Slot(
                    level.dimension().location().toString(),
                    living.chunkPosition().toLong(),
                    perf.ownerUuid().orElse(null));
            if (!PerformanceAdmission.tryAdmit(hostId, slot, gameTime)) continue;
            DISCOVERED_BRAIN_NPCS.add(hostId);
            ACTIVE_MOBILE_NPCS.put(hostId, level.dimension());
        }
    }

    private static void tickPlayer(ServerLevel level, ServerPlayer player, long gameTime) {
        UUID uuid = player.getUUID();
        MobileAuraState state = STATES.computeIfAbsent(uuid, id -> new MobileAuraState());

        if (EIServerConfig.safe(EIServerConfig.SUPPRESS_MOBILE_WHEN_STATIONARY_ACTIVE, Boolean.TRUE)
                && AuraManager.isActive(uuid, gameTime)) {
            // Stationary tier wins: clear mobile effects and withhold mobile pattern unlock while suppressed.
            clearImmediate(level.getServer(), uuid, state);
            state.bumpGenerationAndResetPattern();
            state.suppressed = true;
            return;
        }
        state.suppressed = false;

        BoundHandStack bound = resolveActivePlayerStack(player, state);
        int freePlayNotes = state.verifiedNotesSincePulse;
        state.verifiedNotesSincePulse = 0;

        if (bound == null || TemporaryPropFilter.isTemporaryProp(bound.stack())) {
            state.boundStackRef = null;
            state.boundHand = null;
            state.boundHotbarSlot = -1;
            state.activeMelodyId = null;
            state.bumpGenerationAndResetPattern();
            PerformanceSpellScheduler.stopTier(uuid, PerformerTier.MOBILE, StopReason.SILENCE);
            handleIdle(level, uuid, state, gameTime, true);
            return;
        }

        ResourceLocation instrumentId = bound.instrumentId();
        ItemStack stack = bound.stack();
        validateOrRebindStack(level.getServer(), uuid, state, bound);

        if (InstrumentDurability.isBroken(stack)) {
            clearImmediate(level.getServer(), uuid, state);
            state.bumpGenerationAndResetPattern();
            PerformanceSpellScheduler.stopTier(uuid, PerformerTier.MOBILE, StopReason.BROKEN);
            return;
        }

        boolean autoplay = ImmersiveMelodiesCompat.isMarkedPlaying(stack);
        boolean hookAvailable = ImmersiveMelodiesFreePlay.hookApplied();
        boolean verifiedFreePlay = isVerifiedFreePlay(state, instrumentId, gameTime);
        boolean compatScreenOnly = !autoplay && !hookAvailable && instrumentId.equals(state.screenOpenInstrumentId);

        AuraSelections.Choice storedChoice = AuraSelections.get(player.getServer())
                .get(uuid, BuffTier.MOBILE, instrumentId);
        if (storedChoice.mode() == SelectionMode.OFF) {
            state.unverifiedBlocked = false;
            state.patternAuthorizedAuraId = null;
            state.perInvocationPulsePending = false;
            state.perInvocationSpellPending = false;
            state.patternMatcher.resetProgress();
            switchAura(level.getServer(), uuid, state, null, instrumentId);
            syncSelectionIfChanged(player, state, instrumentId, null);
            boolean playingOff = autoplay || verifiedFreePlay;
            if (playingOff) {
                state.lastActiveTick = gameTime;
                chargePulse(level, uuid, state, player, stack, null);
            } else {
                handleIdle(level, uuid, state, gameTime, true);
            }
            return;
        }

        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.MOBILE, instrumentId);
        AuraPreset resolvedSaved = MobileInstrumentAuraMapping.resolveFor(player.getServer(), uuid, instrumentId);

        if (!patCfg.requiresPattern()) {
            state.unverifiedBlocked = false;
            boolean playing = autoplay || verifiedFreePlay;
            if (!playing && !compatScreenOnly) {
                PerformanceSpellScheduler.stopTier(uuid, PerformerTier.MOBILE, StopReason.SILENCE);
                handleIdle(level, uuid, state, gameTime, true);
                return;
            }
            syncSelectionIfChanged(player, state, instrumentId, resolvedSaved);
            if (resolvedSaved == null || (resolvedSaved.isSpell() && !playing)) {
                switchAura(level.getServer(), uuid, state, null, instrumentId);
                state.lastActiveTick = gameTime;
                if (playing) chargePulse(level, uuid, state, player, stack, null);
                return;
            }
            switchAura(level.getServer(), uuid, state, resolvedSaved.id(), instrumentId);
            state.lastActiveTick = gameTime;
            runMobileAuraPulse(level, player, state, resolvedSaved, stack, playing);
            if (freePlayNotes > 0 && !autoplay) state.lastActiveTick = gameTime;
            return;
        }

        // 1.8.0: Pattern-required policy on mobile (SELECTED_PATTERN or PATTERN_SELECTS_AURA).
        // Expire SESSION-latched authorization if manual free-play notes stopped beyond the activity window.
        if (state.patternAuthorizedAuraId != null
                && !state.perInvocationSpellPending
                && !state.perInvocationPulsePending
                && !verifiedFreePlay) {
            state.patternAuthorizedAuraId = null;
        }

        AuraPreset authorizedPreset = null;
        boolean authorizedByPattern = false;
        if (state.patternAuthorizedAuraId != null
                && (verifiedFreePlay || state.perInvocationPulsePending || state.perInvocationSpellPending)) {
            authorizedPreset = AuraRegistry.getById(state.patternAuthorizedAuraId)
                    .filter(AuraPreset::enabled)
                    .filter(p -> p.supports(BuffTier.MOBILE))
                    .orElse(null);
            authorizedByPattern = authorizedPreset != null;
        }

        if (authorizedByPattern) {
            state.unverifiedBlocked = false;
            syncSelectionIfChanged(player, state, instrumentId, authorizedPreset);
            switchAura(level.getServer(), uuid, state, authorizedPreset.id(), instrumentId);
            state.lastActiveTick = gameTime;
            runMobileAuraPulse(level, player, state, authorizedPreset, stack, true);
            if (patCfg.latchScope() == PatternLatchScope.PER_INVOCATION && !authorizedPreset.isSpell()) {
                state.perInvocationPulsePending = false;
                state.patternAuthorizedAuraId = null;
            }
            return;
        }

        // Not authorized by a verified manual pattern: check unverified activity (autoplay / missing hook).
        if (autoplay || compatScreenOnly) {
            if (patCfg.unverifiedFallback() == UnverifiedBackendPolicy.LEGACY_FALLBACK && autoplay) {
                // Operator explicitly allowed activity-only autoplay fallback: use saved/default aura only (no switching).
                state.unverifiedBlocked = false;
                syncSelectionIfChanged(player, state, instrumentId, resolvedSaved);
                if (resolvedSaved == null) {
                    switchAura(level.getServer(), uuid, state, null, instrumentId);
                    state.lastActiveTick = gameTime;
                    chargePulse(level, uuid, state, player, stack, null);
                    return;
                }
                switchAura(level.getServer(), uuid, state, resolvedSaved.id(), instrumentId);
                state.lastActiveTick = gameTime;
                runMobileAuraPulse(level, player, state, resolvedSaved, stack, true);
                return;
            }
            // REQUIRE_MANUAL_VERIFIED: autoplay boolean and screen-open fallback cannot satisfy required note order.
            state.unverifiedBlocked = true;
            switchAura(level.getServer(), uuid, state, null, instrumentId);
            PerformanceSpellScheduler.stopTier(uuid, PerformerTier.MOBILE, StopReason.SILENCE);
            return;
        }

        state.unverifiedBlocked = false;
        PerformanceSpellScheduler.stopTier(uuid, PerformerTier.MOBILE, StopReason.SILENCE);
        handleIdle(level, uuid, state, gameTime, true);
    }

    private static void runMobileAuraPulse(ServerLevel level, ServerPlayer player, MobileAuraState state,
                                           AuraPreset aura, ItemStack stack, boolean chargeWear) {
        int radius = resolveMobileRadius(aura);
        PlayerPerformer perf = new PlayerPerformer(player, PerformerTier.MOBILE);
        if (aura.isSpell()) {
            PerformanceSpellScheduler.onActivity(perf, PerformerTier.MOBILE, aura);
        } else {
            applyLegacy(perf, state, aura, radius);
        }
        AuraManager.spawnAuraNotes(player, aura, radius);
        if (chargeWear) chargePulse(level, player.getUUID(), state, player, stack, aura);
    }

    /** NPC mobile pulse: goal-registered or Brain-discovered performers holding an IM instrument. */
    private static void tickPerformer(ServerLevel level, IAuraPerformer perf, long gameTime) {
        UUID id = perf.entity().getUUID();
        MobileAuraState state = STATES.computeIfAbsent(id, k -> new MobileAuraState());
        ItemStack stack = perf.instrumentStack();
        ResourceLocation instrumentId = stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
        boolean discoveredBrainNpc = DISCOVERED_BRAIN_NPCS.contains(id);
        boolean brainStillPlaying = !discoveredBrainNpc || ImmersiveMelodiesCompat.isMarkedPlaying(stack);
        if (instrumentId == null || TemporaryPropFilter.isTemporaryProp(stack)
                || InstrumentDurability.isBroken(stack) || !perf.canPerformNow(level)
                || !brainStillPlaying
                || CompanionSettings.get(level.getServer()).mode(id) == CompanionSettings.Mode.QUIET) {
            if (discoveredBrainNpc) {
                unregisterActiveMobileNpc(id);
                return;
            }
            handleIdle(level, id, state, gameTime, false);
            return;
        }
        if (discoveredBrainNpc) {
            PerformanceAdmission.Slot slot = new PerformanceAdmission.Slot(
                    level.dimension().location().toString(),
                    perf.entity().chunkPosition().toLong(),
                    perf.ownerUuid().orElse(null));
            if (!PerformanceAdmission.refresh(id, slot, gameTime)) {
                unregisterActiveMobileNpc(id);
                return;
            }
        }
        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.MOBILE, instrumentId);
        if (patCfg.requiresPattern() && EIServerConfig.npcPatternPolicySafe() != NpcPatternPolicy.LEGACY_AUTOMATIC) {
            if (discoveredBrainNpc) {
                unregisterActiveMobileNpc(id);
                return;
            }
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
        boolean changed = !Objects.equals(auraId, state.activeAuraId)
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
            state.bumpGenerationAndResetPattern();
            PerformanceSpellScheduler.stopTier(id, PerformerTier.MOBILE, StopReason.BROKEN);
        }
    }

    private static boolean isVerifiedFreePlay(MobileAuraState state, ResourceLocation instrumentId, long gameTime) {
        if (state.screenOpenInstrumentId == null || !state.screenOpenInstrumentId.equals(instrumentId)) return false;
        long window = 2L * EIServerConfig.safe(EIServerConfig.MOBILE_PULSE_INTERVAL_TICKS, 20) + 1;
        return GameClock.within(gameTime, state.lastVerifiedNoteTick, window + 1);
    }

    /** Legacy activity-only callback. */
    static void onVerifiedFreePlayNote(ServerPlayer player) {
        onVerifiedFreePlayNote(player, null);
    }

    /**
     * 1.8.0: a server-observed free-play note ({@code canonicalNote != null} when
     * {@code NoteBroadcastRequest(tone, velocity > 0)} was verified, else {@code null}
     * for activity-only fallback) reached the server while the player has an IM screen open.
     */
    static void onVerifiedFreePlayNote(ServerPlayer player, @Nullable String canonicalNote) {
        if (!ImmersiveMelodiesCompat.isAvailable()) return;
        if (player == null || !player.isAlive() || player.isSpectator()) return;
        UUID uuid = player.getUUID();
        MobileAuraState state = STATES.get(uuid);
        if (state == null || state.screenOpenInstrumentId == null) return;

        long now = player.level().getGameTime();
        if (EIServerConfig.safe(EIServerConfig.SUPPRESS_MOBILE_WHEN_STATIONARY_ACTIVE, Boolean.TRUE)
                && AuraManager.isActive(uuid, now)) {
            // Stationary active suppresses mobile: cannot advance or grant mobile authorization while suppressed.
            state.suppressed = true;
            return;
        }

        BoundHandStack bound = resolveScreenOpenStack(player, state);
        if (bound == null || InstrumentDurability.isBroken(bound.stack())) return;
        validateOrRebindStack(player.getServer(), uuid, state, bound);
        ResourceLocation instrumentId = bound.instrumentId();
        ACTIVE_MOBILE_MUSICIANS.add(uuid);

        AuraSelections.Choice stored = AuraSelections.get(player.getServer()).get(uuid, BuffTier.MOBILE, instrumentId);
        if (stored.mode() == SelectionMode.OFF) {
            state.unverifiedBlocked = false;
            state.patternAuthorizedAuraId = null;
            state.perInvocationPulsePending = false;
            state.perInvocationSpellPending = false;
            state.patternMatcher.resetProgress();
            state.verifiedNotesSincePulse++;
            state.lastVerifiedNoteTick = now;
            state.lastActiveTick = now;
            return;
        }

        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.MOBILE, instrumentId);
        if (!patCfg.requiresPattern()) {
            state.unverifiedBlocked = false;
            state.verifiedNotesSincePulse++;
            if (state.lastVerifiedNoteTick == now) return;
            state.lastVerifiedNoteTick = now;
            state.lastActiveTick = now;
            return;
        }

        // Pattern-required policy on mobile manual free play.
        if (canonicalNote == null) {
            if (patCfg.unverifiedFallback() == UnverifiedBackendPolicy.LEGACY_FALLBACK) {
                state.unverifiedBlocked = false;
                state.verifiedNotesSincePulse++;
                state.lastVerifiedNoteTick = now;
                state.lastActiveTick = now;
            } else {
                state.unverifiedBlocked = true;
                state.lastPatternNoteTick = now;
            }
            return;
        }

        state.unverifiedBlocked = false;
        long freePlayWindow = Math.max(
                EIServerConfig.safe(EIServerConfig.MOBILE_LINGER_TICKS, 60),
                2L * EIServerConfig.safe(EIServerConfig.MOBILE_PULSE_INTERVAL_TICKS, 20) + 2L);
        if (state.patternAuthorizedAuraId != null
                && !state.perInvocationSpellPending
                && !state.perInvocationPulsePending
                && !GameClock.within(now, state.lastVerifiedNoteTick, freePlayWindow)) {
            state.patternAuthorizedAuraId = null;
        }

        AuraPreset resolvedSaved = MobileInstrumentAuraMapping.resolveFor(player.getServer(), uuid, instrumentId);
        String targetAuraId = resolvedSaved == null ? null : resolvedSaved.id();
        syncMobilePatternMatcher(state, instrumentId, patCfg, targetAuraId);

        OrderPatternMatcher.StepOutcome outcome = state.patternMatcher.step(
                state.sessionGeneration, canonicalNote, false, now);
        state.lastPatternNoteTick = now;

        if (outcome.isMatch()) {
            String matchedId = outcome.matchedAuraId();
            AuraPreset matchedPreset = matchedId == null ? null : AuraRegistry.getById(matchedId)
                    .filter(AuraPreset::enabled)
                    .filter(p -> p.supports(BuffTier.MOBILE))
                    .orElse(null);
            if (matchedPreset == null) return;
            if (state.activeAuraId != null && !state.activeAuraId.equals(matchedId)) {
                switchAura(player.getServer(), uuid, state, matchedId, instrumentId);
            }
            state.patternAuthorizedAuraId = matchedId;
            state.verifiedNotesSincePulse++;
            state.lastVerifiedNoteTick = now;
            state.lastActiveTick = now;
            if (patCfg.latchScope() == PatternLatchScope.PER_INVOCATION) {
                state.perInvocationSpellPending = matchedPreset.isSpell();
                state.perInvocationPulsePending = !matchedPreset.isSpell();
            } else {
                state.perInvocationSpellPending = false;
                state.perInvocationPulsePending = false;
            }
            if (patCfg.policy() == ActivationPolicy.PATTERN_SELECTS_AURA) {
                syncSelectionIfChanged(player, state, instrumentId, matchedPreset);
            }
            return;
        }

        // Already authorized in this live SESSION (or keeping a PER_INVOCATION spell warm during warmup).
        if (state.patternAuthorizedAuraId != null
                && (patCfg.latchScope() == PatternLatchScope.SESSION || state.perInvocationSpellPending)) {
            state.verifiedNotesSincePulse++;
            state.lastVerifiedNoteTick = now;
            state.lastActiveTick = now;
        }
    }

    private static void syncMobilePatternMatcher(MobileAuraState state, ResourceLocation instrumentId,
                                                 ResolvedInstrumentPatterns patCfg, @Nullable String targetAuraId) {
        long rev = AuraRegistry.revision();
        int resetTicks = EIServerConfig.patternInactivityResetTicksSafe();
        Map<String, List<String>> runnable = AuraRegistry.runnablePatternsForSession(
                BuffTier.MOBILE, instrumentId, targetAuraId);
        if (state.configuredCatalogRevision != rev
                || state.patternMatcher.sessionGeneration() != state.sessionGeneration
                || state.patternMatcher.policy() != patCfg.policy()
                || state.patternMatcher.domain() != patCfg.domain()) {
            state.configuredCatalogRevision = rev;
            state.patternMatcher.configure(state.sessionGeneration, patCfg.policy(), patCfg.domain(),
                    targetAuraId, runnable, resetTicks);
        } else if (patCfg.policy() == ActivationPolicy.SELECTED_PATTERN) {
            if (!Objects.equals(state.patternMatcher.selectedAuraId(), targetAuraId)) {
                state.patternMatcher.configure(state.sessionGeneration, patCfg.policy(), patCfg.domain(),
                        targetAuraId, runnable, resetTicks);
            } else {
                state.patternMatcher.updateSelectedAura(targetAuraId, resetTicks);
            }
        }
    }

    /** Called by {@link PerformanceSpellScheduler} after a mobile spell commit settles. */
    public static void onSpellInvocationCommitted(UUID performerId) {
        MobileAuraState state = STATES.get(performerId);
        if (state == null || !state.perInvocationSpellPending) return;
        state.perInvocationSpellPending = false;
        state.patternAuthorizedAuraId = null;
        state.lastVerifiedNoteTick = GameClock.NEVER;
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
        boolean waitingOnPattern = state.lastPatternNoteTick != GameClock.NEVER
                && GameClock.within(gameTime, state.lastPatternNoteTick, EIServerConfig.patternInactivityResetTicksSafe());
        if (player && state.screenOpenInstrumentId == null && !waitingOnPattern) {
            ACTIVE_MOBILE_MUSICIANS.remove(id);
        }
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
        // Changing stored selection invalidates temporary pattern authorization/progress and stops old aura/spell immediately.
        state.patternAuthorizedAuraId = null;
        state.perInvocationPulsePending = false;
        state.perInvocationSpellPending = false;
        state.patternMatcher.resetProgress();
        AuraPreset nextResolved = MobileInstrumentAuraMapping.resolveFor(player.getServer(), player.getUUID(), instrumentId);
        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.MOBILE, instrumentId);
        String nextExpectedActive = (choice.mode() == SelectionMode.OFF || patCfg.requiresPattern())
                ? null
                : (nextResolved == null ? null : nextResolved.id());
        if (state.activeAuraId != null && !Objects.equals(state.activeAuraId, nextExpectedActive)) {
            switchAura(player.getServer(), player.getUUID(), state, null, instrumentId);
        }
        sendSelection(player, instrumentId, false);
    }

    /** Re-send the authoritative mobile choice for an instrument (stale-revision recovery, login). */
    public static void resendSelection(ServerPlayer player, @Nullable ResourceLocation instrumentId) {
        if (instrumentId != null) sendSelection(player, instrumentId, false);
    }

    /** Registry republished (reload / operator edit / seed reroll): clear stale pattern unlocks and resync players. */
    public static void reconcileAll(MinecraftServer server) {
        for (Map.Entry<UUID, MobileAuraState> e : STATES.entrySet()) {
            MobileAuraState state = e.getValue();
            state.bumpGenerationAndResetPattern();
            ResourceLocation inst = state.instrumentId != null ? state.instrumentId : state.screenOpenInstrumentId;
            if (inst == null) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player != null) {
                ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.MOBILE, inst);
                AuraPreset nextResolved = MobileInstrumentAuraMapping.resolveFor(server, player.getUUID(), inst);
                String nextAllowed = patCfg.requiresPattern() ? null : (nextResolved == null ? null : nextResolved.id());
                if (state.activeAuraId != null && !Objects.equals(state.activeAuraId, nextAllowed)) {
                    switchAura(server, player.getUUID(), state, null, inst);
                }
                sendSelection(player, inst, false);
            } else if (state.activeAuraId != null) {
                switchAura(server, e.getKey(), state, null, inst);
            }
        }
    }

    private static void sendSelection(ServerPlayer player, ResourceLocation instrumentId, boolean rejected) {
        AuraSelections.Choice stored = AuraSelections.get(player.getServer()).get(player.getUUID(), BuffTier.MOBILE, instrumentId);
        SelectionRules.Outcome out = AuraRegistry.resolveChoice(BuffTier.MOBILE, instrumentId, stored);
        MobileAuraState state = STATES.get(player.getUUID());
        String displayed = (stored.mode() != SelectionMode.OFF && state != null && state.patternAuthorizedAuraId != null)
                ? state.patternAuthorizedAuraId
                : out.auraId();
        EIPacketHandler.sendToPlayer(new SyncAuraSelectionS2CPacket(BuffTier.MOBILE, instrumentId, stored.mode(),
                displayed, out.reason(), rejected, AuraRegistry.revision()), player);
        if (state != null) {
            state.lastSentAuraId = displayed;
            state.lastSentInstrument = instrumentId;
        }
    }

    private static void syncSelectionIfChanged(ServerPlayer player, MobileAuraState state, ResourceLocation instrumentId,
                                               @Nullable AuraPreset aura) {
        String id = aura == null ? null : aura.id();
        if (!instrumentId.equals(state.lastSentInstrument) || !Objects.equals(id, state.lastSentAuraId)) {
            sendSelection(player, instrumentId, false);
        }
    }

    // --- Screen lifecycle ---------------------------------------------------------------

    /** Client reported an IM screen opened (throttled; the instrument must be held). */
    public static void onScreenOpened(ServerPlayer player, ResourceLocation instrumentId) {
        long now = player.level().getGameTime();
        MobileAuraState state = STATES.computeIfAbsent(player.getUUID(), id -> new MobileAuraState());
        Long last = LAST_OPEN_PACKET_TICK.get(player.getUUID());
        // Allow genuine screen instrument transitions (e.g. swapping held IM instrument and opening)
        // while throttling repeat opens for the same instrument within 5 ticks.
        if (instrumentId.equals(state.screenOpenInstrumentId)
                && GameClock.within(now, last == null ? GameClock.NEVER : last, 5)) {
            return;
        }
        LAST_OPEN_PACKET_TICK.put(player.getUUID(), now);
        BoundHandStack bound = findHeldMatching(player, instrumentId, state.boundHand);
        if (bound == null) {
            EffectiveInstrumentsMod.LOGGER.debug("Ignoring mobile screen-open for '{}' from {} — instrument not held",
                    instrumentId, player.getName().getString());
            return;
        }
        validateOrRebindStack(player.getServer(), player.getUUID(), state, bound);
        state.screenOpenInstrumentId = instrumentId;
        ACTIVE_MOBILE_MUSICIANS.add(player.getUUID());
        sendSelection(player, instrumentId, false);
    }

    public static void onScreenClosed(ServerPlayer player, ResourceLocation instrumentId) {
        LAST_OPEN_PACKET_TICK.remove(player.getUUID());
        MobileAuraState state = STATES.get(player.getUUID());
        if (state == null) return;
        if (instrumentId.equals(state.screenOpenInstrumentId)) {
            state.screenOpenInstrumentId = null;
            // Closing the free-play screen clears partial recognition and temporary manual authorization.
            state.bumpGenerationAndResetPattern();
            if (ImmersiveMelodiesCompat.findActivePlayingStack(player) == null) {
                PerformanceSpellScheduler.stopTier(player.getUUID(), PerformerTier.MOBILE, StopReason.CLOSED);
            }
        }
    }

    public static void onPlayerLogout(UUID playerId) {
        retire(ServerLifecycleHooks.getCurrentServer(), playerId);
    }

    /** Death / dimension change / broken instrument: release now, keep nothing open. */
    public static void onExplicitClear(ServerPlayer player) {
        MobileAuraState state = STATES.get(player.getUUID());
        if (state == null) return;
        state.screenOpenInstrumentId = null;
        state.boundStackRef = null;
        state.boundHand = null;
        state.boundHotbarSlot = -1;
        state.activeMelodyId = null;
        state.bumpGenerationAndResetPattern();
        clearImmediate(player.getServer(), player.getUUID(), state);
    }

    /** Master switch off: release every mobile performer. */
    public static void releaseAll(MinecraftServer server) {
        for (Map.Entry<UUID, MobileAuraState> e : STATES.entrySet()) {
            e.getValue().bumpGenerationAndResetPattern();
            clearImmediate(server, e.getKey(), e.getValue());
        }
    }

    /** Server stopped. */
    public static void clearForServerStop() {
        STATES.clear();
        LAST_OPEN_PACKET_TICK.clear();
        ACTIVE_MOBILE_MUSICIANS.clear();
        ACTIVE_MOBILE_NPCS.clear();
        DISCOVERED_BRAIN_NPCS.clear();
        LAST_DISCOVERY.clear();
    }

    /** Adapter API: an NPC performer entered a mobile performance in its current level. */
    public static void registerActiveMobileNpc(UUID entityId) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(entityId) != null) {
                registerActiveMobileNpc(entityId, level.dimension());
                return;
            }
        }
    }

    public static void registerActiveMobileNpc(UUID entityId, ResourceKey<Level> dimension) {
        DISCOVERED_BRAIN_NPCS.remove(entityId);
        ACTIVE_MOBILE_NPCS.put(entityId, dimension);
    }

    public static void unregisterActiveMobileNpc(UUID entityId) {
        ACTIVE_MOBILE_NPCS.remove(entityId);
        if (DISCOVERED_BRAIN_NPCS.remove(entityId)) {
            PerformanceAdmission.release(entityId);
        }
        retire(ServerLifecycleHooks.getCurrentServer(), entityId);
        PerformanceSpellScheduler.stop(entityId, StopReason.CLOSED);
    }

    public static Set<UUID> activeMobileNpcIds() {
        return Set.copyOf(ACTIVE_MOBILE_NPCS.keySet());
    }

    public static boolean isMobileNpcActive(UUID entityId) {
        return ACTIVE_MOBILE_NPCS.containsKey(entityId);
    }

    // --- Hand / stack session binding helpers -----------------------------------------

    /** Exact currently bound mobile ItemStack for {@link PlayerPerformer}, or {@code null}. */
    @Nullable
    public static ItemStack boundPlayerStack(ServerPlayer player) {
        MobileAuraState state = STATES.get(player.getUUID());
        if (state == null || state.boundHand == null || state.boundStackRef == null) return null;
        ItemStack inHand = player.getItemInHand(state.boundHand);
        if (inHand.isEmpty() || inHand != state.boundStackRef || TemporaryPropFilter.isTemporaryProp(inHand)) {
            return null;
        }
        if (state.boundHand == InteractionHand.MAIN_HAND && player.getInventory().selected != state.boundHotbarSlot) {
            return null;
        }
        return inHand;
    }

    @Nullable
    private static BoundHandStack resolveActivePlayerStack(ServerPlayer player, MobileAuraState state) {
        // 1. If a free-play screen is open and the bound stack still matches, prefer the exact open hand/stack
        //    (even when dual-wielding two identical IM instruments).
        if (state.screenOpenInstrumentId != null) {
            BoundHandStack open = resolveScreenOpenStack(player, state);
            if (open != null && (!ImmersiveMelodiesCompat.isAvailable()
                    || ImmersiveMelodiesCompat.findActivePlayingStack(player) == null
                    || open.instrumentId().equals(state.screenOpenInstrumentId))) {
                // If another hand is actively autoplaying while this screen is idle under LEGACY_ACTIVITY,
                // let autoplay win unless pattern mode or verified free-play is active on the open screen.
                ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(BuffTier.MOBILE, open.instrumentId());
                if (patCfg.requiresPattern() || ImmersiveMelodiesCompat.isMarkedPlaying(open.stack())
                        || isVerifiedFreePlay(state, open.instrumentId(), player.level().getGameTime())) {
                    return open;
                }
            }
        }
        // 2. Autoplaying held stack (preferring currently bound hand on dual-identical stacks).
        for (InteractionHand hand : handPreference(state.boundHand)) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.isEmpty() || TemporaryPropFilter.isTemporaryProp(stack)) continue;
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (itemId == null || !MobileInstrumentAuraMapping.hasMapping(itemId)) continue;
            if (!ImmersiveMelodiesCompat.isMarkedPlaying(stack)) continue;
            if (!InstrumentDurability.isBroken(stack)) {
                int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
                return new BoundHandStack(itemId, hand, slot, stack);
            }
        }
        // 3. Open screen fallback (including broken-stack detection).
        if (state.screenOpenInstrumentId != null) {
            return resolveScreenOpenStack(player, state);
        }
        // 4. Broken autoplaying stack check so broken cleanup runs cleanly.
        ImmersiveMelodiesCompat.HeldInstrument broken = ImmersiveMelodiesCompat.findActivePlayingStack(player);
        if (broken != null) {
            InteractionHand hand = broken.stack() == player.getOffhandItem() && broken.stack() != player.getMainHandItem()
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
            return new BoundHandStack(broken.instrumentId(), hand, slot, broken.stack());
        }
        return null;
    }

    @Nullable
    private static BoundHandStack resolveScreenOpenStack(ServerPlayer player, MobileAuraState state) {
        if (state.screenOpenInstrumentId == null) return null;
        return findHeldMatching(player, state.screenOpenInstrumentId, state.boundHand);
    }

    @Nullable
    private static BoundHandStack findHeldMatching(ServerPlayer player, @Nullable ResourceLocation instrumentId,
                                                   @Nullable InteractionHand preferredHand) {
        if (instrumentId == null) return null;
        BoundHandStack brokenFallback = null;
        for (InteractionHand hand : handPreference(preferredHand)) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.isEmpty() || TemporaryPropFilter.isTemporaryProp(stack)) continue;
            if (!instrumentId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) continue;
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
            BoundHandStack candidate = new BoundHandStack(instrumentId, hand, slot, stack);
            if (InstrumentDurability.isBroken(stack)) {
                if (brokenFallback == null) brokenFallback = candidate;
                continue;
            }
            return candidate;
        }
        return brokenFallback;
    }

    private static InteractionHand[] handPreference(@Nullable InteractionHand preferred) {
        return preferred == InteractionHand.OFF_HAND
                ? new InteractionHand[]{InteractionHand.OFF_HAND, InteractionHand.MAIN_HAND}
                : new InteractionHand[]{InteractionHand.MAIN_HAND, InteractionHand.OFF_HAND};
    }

    private static void validateOrRebindStack(@Nullable MinecraftServer server, UUID uuid,
                                              MobileAuraState state, BoundHandStack current) {
        String melody = ImmersiveMelodiesCompat.readMelodyId(current.stack());
        boolean swapped = state.boundStackRef != null
                && (current.stack() != state.boundStackRef
                        || current.hand() != state.boundHand
                        || current.hotbarSlot() != state.boundHotbarSlot);
        boolean melodyClearedOrChanged = state.activeMelodyId != null
                && !state.activeMelodyId.isEmpty()
                && !state.activeMelodyId.equals(melody);
        if (swapped || melodyClearedOrChanged) {
            if (server != null && state.activeAuraId != null) {
                switchAura(server, uuid, state, null, current.instrumentId());
            }
            state.bumpGenerationAndResetPattern();
        }
        state.boundStackRef = current.stack();
        state.boundHand = current.hand();
        state.boundHotbarSlot = current.hotbarSlot();
        state.activeMelodyId = melody;
    }

    /** The held stack for an instrument id, main hand first. */
    @Nullable
    static ItemStack resolveHeldStackFor(ServerPlayer player, @Nullable ResourceLocation instrumentId) {
        BoundHandStack found = findHeldMatching(player, instrumentId, InteractionHand.MAIN_HAND);
        return found == null ? null : found.stack();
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

    /** Fuller view for the status indicator and diagnostics. */
    @Nullable
    public static Status status(UUID id) {
        return status(id, 0L);
    }

    @Nullable
    public static Status status(UUID id, long nowGameTime) {
        MobileAuraState s = STATES.get(id);
        if (s == null) return null;
        return new Status(
                s.instrumentId != null ? s.instrumentId : s.screenOpenInstrumentId,
                s.activeAuraId,
                s.lastTargetCount,
                s.suppressed,
                s.screenOpenInstrumentId != null,
                s.lastVerifiedNoteTick,
                s.lastActiveTick,
                s.sessionGeneration,
                s.unverifiedBlocked,
                s.patternMatchedCount(nowGameTime),
                s.patternExpectedLength(nowGameTime),
                s.patternExpectedAuraId(nowGameTime),
                s.lastPatternNoteTick
        );
    }

    public record Status(
            @Nullable ResourceLocation instrumentId,
            @Nullable String auraId,
            int targets,
            boolean suppressed,
            boolean screenOpen,
            long lastNoteTick,
            long lastActiveTick,
            long sessionGeneration,
            boolean unverifiedBlocked,
            int patternMatchedNotes,
            int patternExpectedLength,
            @Nullable String patternExpectedAuraId,
            long lastPatternNoteTick
    ) {}

    public record MobileStateView(@Nullable ResourceLocation instrumentId, String auraId, int affectedTargetCount) {}

    private ImmersiveMelodiesAuraHandler() {}
}

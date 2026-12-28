package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraAction;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.aura.TargetingProfile;
import com.crims.effectiveinstruments.aura.TargetingProfiles;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SpellStatusS2CPacket;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerRadiusModifier;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-owned timing and deduplication of musical spell casts for every
 * performer type and tier (stationary/mobile × player/NPC). One session per
 * performer UUID, validated each tick against its dimension, tier, aura and
 * registry revision.
 *
 * <p>Inputs: {@link #onActivity} (a stationary note or a verified mobile playback
 * pulse — never a screen-open or aura-selection packet) and {@link #tickLevel}.
 * The pure {@link SpellSessionMachine} decides; this class supplies world facts,
 * enforces the per-level commit budget fairly, reserves cooldowns in the
 * persistent {@link SpellCooldownLedger} before any native side effect, and
 * hands one {@link PerformanceCastContext} per commit to the provider.
 *
 * <p>Server thread only.
 */
public final class PerformanceSpellScheduler {

    private static final Map<UUID, Session> SESSIONS = new LinkedHashMap<>();
    /** Reentrancy guard: spell events or addon callbacks cannot trigger a nested musical cast. */
    private static boolean committing = false;
    private static long lastLedgerPruneTick = Long.MIN_VALUE;
    private static long debugWindowStart = Long.MIN_VALUE;
    private static int debugLinesInWindow = 0;
    /** Bound on concurrent sessions (performers), far above any sane scene. */
    static final int MAX_SESSIONS = 4096;

    static final class Session {
        final UUID performerId;
        final boolean player;
        final ResourceKey<Level> dimension;
        final PerformerTier tier;
        final String auraId;
        final long revision;
        final SpellSessionMachine machine = new SpellSessionMachine();
        long lastCommitAttemptTick = Long.MIN_VALUE;
        long lastResultTick = Long.MIN_VALUE;
        @Nullable CastResult lastResult;
        @Nullable SpellStatus sentStatus;
        @Nullable String sentReason;
        long sentAt = Long.MIN_VALUE;
        int lastWarmupTicks;
        long lastReadyAt = Long.MIN_VALUE;

        Session(UUID performerId, boolean player, ResourceKey<Level> dimension, PerformerTier tier,
                String auraId, long revision) {
            this.performerId = performerId;
            this.player = player;
            this.dimension = dimension;
            this.tier = tier;
            this.auraId = auraId;
            this.revision = revision;
        }
    }

    // --- Inputs ---

    /**
     * A stationary note or a verified mobile playback pulse from a performer whose
     * effective aura is a spell action. Several calls in one tick count once.
     */
    public static void onActivity(IAuraPerformer perf, PerformerTier tier, AuraPreset aura) {
        if (!aura.isSpell()) return;
        LivingEntity entity = perf.entity();
        if (!(entity.level() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        long now = SpellCooldownLedger.clock(server);
        UUID id = entity.getUUID();
        Session s = SESSIONS.get(id);
        if (s != null && s.tier == PerformerTier.STATIONARY && tier == PerformerTier.MOBILE
                && s.machine.state() != SpellSessionMachine.State.IDLE && suppressMobile()) {
            // Stationary precedence: an active stationary performance suppresses mobile casts.
            return;
        }
        if (s != null && (!s.auraId.equals(aura.id()) || s.tier != tier
                || !s.dimension.equals(level.dimension()) || s.revision != AuraRegistry.revision())) {
            StopReason why = !s.dimension.equals(level.dimension()) ? StopReason.DIMENSION_CHANGE
                    : s.tier != tier ? StopReason.TIER_SUPPRESSED
                    : s.revision != AuraRegistry.revision() ? StopReason.RELOAD
                    : StopReason.AURA_CHANGED;
            endSession(s, why);
            s = null;
        }
        if (s == null) {
            if (SESSIONS.size() >= MAX_SESSIONS) return;
            s = new Session(id, perf.isPlayer(), level.dimension(), tier, aura.id(), AuraRegistry.revision());
            SESSIONS.put(id, s);
        }
        s.machine.onActivity(now);
    }

    /** Explicit stop (close, break, death, logout, dimension change, veto, ...). */
    public static void stop(UUID performerId, StopReason reason) {
        Session s = SESSIONS.get(performerId);
        if (s != null) {
            endSession(s, reason);
        } else {
            // No live session, but a field from an earlier one may still exist.
            SpellProviders.registered().ifPresent(p -> p.stopPerformer(performerId, reason));
        }
    }

    /** Stop only when the performer's live spell session belongs to {@code tier}. */
    public static void stopTier(UUID performerId, PerformerTier tier, StopReason reason) {
        Session s = SESSIONS.get(performerId);
        if (s != null && s.tier == tier) {
            endSession(s, reason);
        }
    }

    /** Reload / provider refresh: invalidate every session and owned field; cooldown locks are kept. */
    public static void invalidateAll(StopReason reason) {
        for (Session s : List.copyOf(SESSIONS.values())) endSession(s, reason);
        SESSIONS.clear();
        SpellProviders.registered().ifPresent(p -> p.stopAll(reason));
    }

    /** Server stopping: drop everything (fields are discarded before the final save). */
    public static void onServerStopping() {
        invalidateAll(StopReason.SERVER_STOPPING);
        committing = false;
    }

    // --- Tick ---

    public static void tickLevel(ServerLevel level) {
        MinecraftServer server = level.getServer();
        long now = SpellCooldownLedger.clock(server);
        if (level.dimension() == Level.OVERWORLD && (lastLedgerPruneTick == Long.MIN_VALUE
                || now - lastLedgerPruneTick >= 1200 || now < lastLedgerPruneTick)) {
            lastLedgerPruneTick = now;
            SpellCooldownLedger.get(server).prune(now);
        }
        if (SESSIONS.isEmpty()) return;

        List<Session> here = new ArrayList<>();
        for (Session s : SESSIONS.values()) {
            if (s.dimension.equals(level.dimension())) here.add(s);
        }
        if (here.isEmpty()) return;
        // Fairness: sessions that waited longest for a commit go first.
        here.sort(Comparator.comparingLong(s -> s.lastCommitAttemptTick));

        int budget = configOr(() -> EIServerConfig.IRONS_MAX_SPELL_COMMITS_PER_LEVEL_TICK.get(), 8);
        SpellCooldownLedger ledger = SpellCooldownLedger.get(server);
        Optional<SpellProvider> provider = SpellProviders.registered();

        for (Session s : here) {
            if (!SESSIONS.containsKey(s.performerId)) continue;
            LivingEntity entity = resolveEntity(server, level, s);
            if (entity == null) {
                endSession(s, s.player ? StopReason.LOGOUT : StopReason.REMOVED);
                continue;
            }
            if (!entity.isAlive()) {
                endSession(s, StopReason.DEATH);
                continue;
            }
            Optional<IAuraPerformer> wrapped = PerformerRegistry.wrap(entity, s.tier);
            if (wrapped.isEmpty()) {
                endSession(s, StopReason.REMOVED);
                continue;
            }
            IAuraPerformer perf = wrapped.get();
            Optional<AuraPreset> auraOpt = AuraRegistry.getById(s.auraId);
            if (auraOpt.isEmpty() || !auraOpt.get().isSpell()) {
                endSession(s, StopReason.RELOAD);
                continue;
            }
            AuraPreset aura = auraOpt.get();
            AuraAction.SpellCast action = aura.spellAction();

            AuraManager.PlayerAuraState statState = s.tier == PerformerTier.STATIONARY ? AuraManager.getState(s.performerId) : null;
            com.crims.effectiveinstruments.aura.InstrumentSession statSession = statState == null ? null : statState.getSession();
            if (statSession != null && statSession.isPlaced()) {
                if (!(entity instanceof ServerPlayer sp) || !AuraManager.isPlacedSessionValid(sp, statSession)) {
                    endSession(s, StopReason.CLOSED);
                    continue;
                }
            } else {
                ItemStack instrument = perf.instrumentStack();
                if (instrument.isEmpty() || !boundInstrument(s, perf, instrument)) {
                    endSession(s, StopReason.CLOSED);
                    continue;
                }
                if (InstrumentDurability.isBroken(instrument)) {
                    endSession(s, StopReason.BROKEN);
                    continue;
                }
            }

            String blocked = blockedReason(aura, perf, level);
            boolean active = isActive(s, entity, level, now);
            int warmup = 0;
            long readyAt = Long.MIN_VALUE;
            if (blocked == null && provider.isPresent()) {
                warmup = Math.max(configOr(() -> EIServerConfig.IRONS_MIN_PERFORMANCE_WARMUP_TICKS.get(), 20),
                        provider.get().nativeCastTicks(action.spellId(), action.spellLevel(), entity));
                readyAt = readyAt(s, ledger, provider.get(), entity, action.spellId(), now);
            }
            s.lastWarmupTicks = warmup;
            s.lastReadyAt = readyAt;

            SpellSessionMachine.Decision d = s.machine.tick(now, new SpellSessionMachine.Inputs(
                    active, warmup, readyAt, blocked, false, budget > 0));
            if (d == SpellSessionMachine.Decision.SILENCED) {
                // Ordinary inactivity: expire the field family promptly.
                provider.ifPresent(p -> p.stopPerformer(s.performerId, StopReason.SILENCE));
            } else if (d == SpellSessionMachine.Decision.COMMIT) {
                budget--;
                s.lastCommitAttemptTick = now;
                CastResult result = commit(s, perf, aura, action, now, ledger, provider.orElse(null));
                s.machine.onResult(now, result);
                s.lastResult = result;
                s.lastResultTick = now;
                if (result.outcome().committed()) {
                    if (s.tier == PerformerTier.STATIONARY) {
                        AuraManager.onSpellInvocationCommitted(s.performerId);
                    } else {
                        com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler
                                .onSpellInvocationCommitted(s.performerId);
                    }
                }
                debug(now, "cast {} aura={} spell={} tier={} outcome={} affected={} detail={}",
                        entity.getName().getString(), aura.id(), action.spellId(), s.tier,
                        result.outcome(), result.affected(), result.detail());
                if (result.outcome() == CastOutcome.FAULT) {
                    endSession(s, StopReason.FAULT);
                    continue;
                }
            }
            if (s.player && entity instanceof ServerPlayer sp) publishStatus(s, sp, aura, now);
        }

        // Prune sessions that have been idle long past the activity window.
        SESSIONS.values().removeIf(s -> s.dimension.equals(level.dimension())
                && s.machine.state() == SpellSessionMachine.State.IDLE
                && s.machine.lastActivityTick() != Long.MIN_VALUE
                && now - s.machine.lastActivityTick() > 2400);
    }

    private static CastResult commit(Session s, IAuraPerformer perf, AuraPreset aura, AuraAction.SpellCast action,
                                     long now, SpellCooldownLedger ledger, @Nullable SpellProvider provider) {
        if (committing) return CastResult.of(CastOutcome.DEFERRED);
        if (provider == null || !provider.status().available()) {
            return CastResult.of(CastOutcome.UNAVAILABLE, SpellAvailability.PROVIDER_UNAVAILABLE.translationKey(), null);
        }
        LivingEntity entity = perf.entity();
        boolean mobile = s.tier == PerformerTier.MOBILE;
        int minInterval = Math.max(action.minimumIntervalTicks(), mobile
                ? configOr(() -> EIServerConfig.IRONS_MOBILE_MIN_CAST_INTERVAL_TICKS.get(), 160)
                : configOr(() -> EIServerConfig.IRONS_STATIONARY_MIN_CAST_INTERVAL_TICKS.get(), 100));
        boolean sharing = configOr(() -> EIServerConfig.IRONS_RESPECT_SHARED_SPELL_COOLDOWNS.get(), true);
        // Player + sharing: the native per-player cooldown is the per-spell authority and
        // the provider updates it. Otherwise EI's ledger holds a native-length lock.
        int ledgerSpellCooldown = s.player && sharing ? 0 : provider.effectiveCooldownTicks(action.spellId(), entity);
        String spellKey = action.spellId().toString();
        boolean[] reserved = {false};
        Runnable reserve = () -> {
            if (reserved[0]) return;
            reserved[0] = true;
            ledger.commit(s.performerId, spellKey, now, minInterval, ledgerSpellCooldown);
        };

        TargetingProfile profile = profileFor(perf, aura, mobile);
        float radiusCap = radiusCap(perf, aura, action, mobile, provider);
        ServerLevel level = (ServerLevel) entity.level();
        PerformanceCastContext ctx = new PerformanceCastContext(
                UUID.randomUUID(), perf, perf.ownerUuid().orElse(null), level.dimension(), aura.id(), action,
                s.tier, aura.polarity(), AuraRegistry.revision(), profile, radiusCap,
                configOr(() -> EIServerConfig.IRONS_RESOURCE_MODE.get(), SpellResourceMode.INSTRUMENT),
                sharing,
                configOr(() -> EIServerConfig.IRONS_ALLOW_MOB_TRANSFORMATIONS.get(), false),
                configOr(() -> EIServerConfig.IRONS_MAX_OWNED_SPELL_ENTITIES_PER_PERFORMER.get(), 4),
                configOr(() -> EIServerConfig.IRONS_MAX_ACTIVE_FIELD_FAMILIES_PER_PERFORMER.get(), 1),
                now, reserve);

        CastResult result;
        committing = true;
        try {
            result = provider.execute(ctx);
        } catch (Throwable t) {
            // A fault after possible side effects keeps the reservation: refunding and
            // retrying a partially executed cast could duplicate effects.
            reserve.run();
            EffectiveInstrumentsMod.LOGGER.error("EI spell cast faulted (aura={}, spell={}, performer={}) — session stopped",
                    aura.id(), action.spellId(), entity.getName().getString(), t);
            result = CastResult.of(CastOutcome.FAULT, CastOutcome.FAULT.translationKey(), t.getClass().getSimpleName());
        } finally {
            committing = false;
        }
        if (result.outcome().committed()) reserve.run();
        return result;
    }

    // --- Inputs from the world ---

    @Nullable
    private static LivingEntity resolveEntity(MinecraftServer server, ServerLevel level, Session s) {
        if (s.player) {
            ServerPlayer p = server.getPlayerList().getPlayer(s.performerId);
            if (p == null || p.level() != level) return null;
            return p;
        }
        Entity e = level.getEntity(s.performerId);
        return e instanceof LivingEntity le ? le : null;
    }

    private static boolean isActive(Session s, LivingEntity entity, ServerLevel level, long now) {
        if (s.tier == PerformerTier.STATIONARY) {
            return AuraManager.isActive(entity.getUUID(), level.getGameTime());
        }
        long last = s.machine.lastActivityTick();
        if (last == Long.MIN_VALUE) return false;
        int pulse = configOr(() -> EIServerConfig.MOBILE_PULSE_INTERVAL_TICKS.get(), 20);
        long window = Math.max(40, 2L * pulse + 1);
        return now - last <= window && now >= last;
    }

    /** Stationary players: the aura must belong to the instrument (and hand) they opened. */
    private static boolean boundInstrument(Session s, IAuraPerformer perf, ItemStack instrument) {
        if (!s.player || s.tier != PerformerTier.STATIONARY) return true;
        AuraManager.PlayerAuraState state = AuraManager.getState(s.performerId);
        if (state == null || state.getCurrentInstrumentId() == null) return true;
        com.crims.effectiveinstruments.aura.InstrumentSession session = state.getSession();
        if (session != null && session.hand() != null) {
            ItemStack inHand = perf.entity().getItemInHand(session.hand());
            return !inHand.isEmpty() && session.instrumentId().equals(BuiltInRegistries.ITEM.getKey(inHand.getItem()));
        }
        Identifier opened = state.getCurrentInstrumentId();
        for (ItemStack held : java.util.List.of(perf.entity().getMainHandItem(), perf.entity().getOffhandItem())) {
            if (held.isEmpty()) continue;
            if (opened.equals(BuiltInRegistries.ITEM.getKey(held.getItem()))) return true;
        }
        return false;
    }

    @Nullable
    private static String blockedReason(AuraPreset aura, IAuraPerformer perf, ServerLevel level) {
        if (!configOr(() -> EIServerConfig.ENABLED.get(), true)) return "spell.effectiveinstruments.blocked.disabled";
        if (!aura.enabled()) return "spell.effectiveinstruments.blocked.aura_disabled";
        if (aura.isOffensive() && !configOr(() -> EIServerConfig.OFFENSIVE_AURAS_ENABLED.get(), true)) {
            return "spell.effectiveinstruments.blocked.offensive_disabled";
        }
        Optional<ResolvedAuraCatalog.Entry> entry = AuraRegistry.resolved(aura.id());
        if (entry.isPresent() && !entry.get().resolution().availability().available()) {
            return entry.get().resolution().availability().translationKey();
        }
        if (SpellProviders.available().isEmpty()) return SpellAvailability.PROVIDER_UNAVAILABLE.translationKey();
        if (!perf.isPlayer() && !perf.canPerformNow(level)) return "spell.effectiveinstruments.blocked.performer_veto";
        // An NPC that should have an owner (e.g. a summon whose summoner is unloaded)
        // cannot tell its allies apart: stop offensive casts instead of guessing.
        if (!perf.isPlayer() && aura.isOffensive() && perf.ownerUuid().isEmpty()
                && com.crims.effectiveinstruments.performer.OwnerResolver.ownershipUnresolved(perf.entity())) {
            return "spell.effectiveinstruments.blocked.owner_unresolved";
        }
        return null;
    }

    private static long readyAt(Session s, SpellCooldownLedger ledger, SpellProvider provider,
                                LivingEntity entity, Identifier spellId, long now) {
        long at = ledger.book().readyAt(s.performerId, spellId.toString());
        boolean sharing = configOr(() -> EIServerConfig.IRONS_RESPECT_SHARED_SPELL_COOLDOWNS.get(), true);
        if (s.player && sharing && entity instanceof ServerPlayer sp) {
            int nativeRemaining = provider.nativeCooldownRemaining(sp, spellId);
            if (nativeRemaining > 0) at = Math.max(at, now + nativeRemaining);
        }
        return at;
    }

    private static TargetingProfile profileFor(IAuraPerformer perf, AuraPreset aura, boolean mobile) {
        boolean offensive = aura.polarity() == Polarity.NEGATIVE;
        TargetingProfile base = mobile
                ? (offensive ? TargetingProfiles.mobileOffensive() : TargetingProfiles.mobilePositive())
                : (offensive ? TargetingProfiles.offensive() : TargetingProfiles.positive());
        if (perf.isPlayer()) return base;
        int npcCap = configOr(() -> EIServerConfig.NPCS_MAX_TARGETS_PER_TICK_PER_PERFORMER.get(), 16);
        return new TargetingProfile(base.allowedCategories(), Math.min(base.maxTargetsPerTick(), npcCap), offensive);
    }

    /**
     * EI's restriction of the native area. Native geometry is the maximum; the preset
     * radius, the mobile multiplier and mobile default radius, the NPC multiplier and
     * Pehkui scaling may each shrink it once — never enlarge it.
     */
    static float radiusCap(IAuraPerformer perf, AuraPreset aura, AuraAction.SpellCast action, boolean mobile,
                           SpellProvider provider) {
        float nativeRadius = provider.nativeRadius(action.spellId(), action.spellLevel(), perf.entity());
        if (nativeRadius <= 0) return 0f;
        float cap = nativeRadius;
        if (aura.radiusOverride() >= 0) cap = Math.min(cap, aura.radiusOverride());
        if (mobile) {
            double mult = configOr(() -> EIServerConfig.IRONS_MOBILE_RADIUS_MULTIPLIER.get(), 0.75);
            float mobileBound = aura.radiusOverride() >= 0 ? aura.radiusOverride()
                    : configOr(() -> EIServerConfig.MOBILE_DEFAULT_RADIUS.get(), 8);
            cap = Math.min(cap, (float) Math.min(nativeRadius * mult, mobileBound));
        }
        if (!perf.isPlayer()) {
            double mult = configOr(() -> EIServerConfig.NPCS_PERFORMER_AURA_RADIUS_MULTIPLIER.get(), 0.75);
            mult *= PerformerRadiusModifier.Registry.applyAll(perf);
            cap = (float) (cap * mult);
        }
        return Math.max(1f, Math.min(nativeRadius, cap));
    }

    private static boolean suppressMobile() {
        return configOr(() -> EIServerConfig.SUPPRESS_MOBILE_WHEN_STATIONARY_ACTIVE.get(), true);
    }

    // --- Status ---

    private static void publishStatus(Session s, ServerPlayer player, AuraPreset aura, long now) {
        SpellStatus status;
        String reason = "";
        long remaining = 0;
        SpellSessionMachine m = s.machine;
        switch (m.state()) {
            case IDLE -> status = SpellStatus.IDLE;
            case WARMING -> {
                status = SpellStatus.PREPARING;
                remaining = Math.max(0, s.lastWarmupTicks - (now - m.warmupStartTick()));
            }
            case READY, CASTING_COMMIT -> {
                CastOutcome last = m.lastOutcome();
                if (last == CastOutcome.NO_TARGET && s.lastResultTick != Long.MIN_VALUE && now - s.lastResultTick < 60) {
                    status = SpellStatus.NO_TARGETS;
                    reason = m.lastReasonKey() == null ? "" : m.lastReasonKey();
                } else if ((last == CastOutcome.INSUFFICIENT_MANA || last == CastOutcome.CANCELLED
                        || last == CastOutcome.DENIED) && s.lastResultTick != Long.MIN_VALUE && now - s.lastResultTick < 60) {
                    status = SpellStatus.DENIED;
                    reason = m.lastReasonKey() == null ? "" : m.lastReasonKey();
                } else {
                    status = SpellStatus.READY;
                }
            }
            case COOLDOWN -> {
                status = SpellStatus.COOLDOWN;
                remaining = s.lastReadyAt == Long.MIN_VALUE ? 0 : Math.max(0, s.lastReadyAt - now);
            }
            case UNAVAILABLE -> {
                status = SpellStatus.DENIED;
                reason = m.blockedReason() != null ? m.blockedReason()
                        : m.lastReasonKey() == null ? "" : m.lastReasonKey();
            }
            default -> status = SpellStatus.PLAYING;
        }
        boolean changed = status != s.sentStatus || !reason.equals(s.sentReason);
        boolean refresh = (status == SpellStatus.COOLDOWN || status == SpellStatus.PREPARING)
                && (s.sentAt == Long.MIN_VALUE || now - s.sentAt >= 40);
        if (!changed && !refresh) return;
        s.sentStatus = status;
        s.sentReason = reason;
        s.sentAt = now;
        EIPacketHandler.sendToPlayer(new SpellStatusS2CPacket(aura.id(), status, (int) Math.min(Integer.MAX_VALUE, remaining),
                reason, s.tier == PerformerTier.MOBILE), player);
    }

    private static void endSession(Session s, StopReason reason) {
        SESSIONS.remove(s.performerId);
        SpellProviders.registered().ifPresent(p -> p.stopPerformer(s.performerId, reason));
        if (s.player) {
            MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                ServerPlayer p = server.getPlayerList().getPlayer(s.performerId);
                if (p != null && reason == StopReason.BROKEN) {
                    EIPacketHandler.sendToPlayer(new SpellStatusS2CPacket(s.auraId, SpellStatus.DENIED, 0,
                            "spell.effectiveinstruments.blocked.broken", s.tier == PerformerTier.MOBILE), p);
                } else if (p != null && s.sentStatus != null && s.sentStatus != SpellStatus.IDLE) {
                    EIPacketHandler.sendToPlayer(new SpellStatusS2CPacket(s.auraId, SpellStatus.IDLE, 0, "",
                            s.tier == PerformerTier.MOBILE), p);
                }
            }
        }
    }

    // --- Diagnostics ---

    /** Bounded diagnostic lines for one performer. */
    public static List<String> describe(UUID performerId, @Nullable MinecraftServer server) {
        List<String> out = new ArrayList<>();
        Session s = SESSIONS.get(performerId);
        if (s == null) {
            out.add("Spell session: none");
        } else {
            long now = server == null ? 0 : SpellCooldownLedger.clock(server);
            SpellSessionMachine m = s.machine;
            out.add("Spell session: aura=" + s.auraId + " tier=" + s.tier + " state=" + m.state()
                    + " warmup=" + s.lastWarmupTicks + "t activityUpdates=" + m.activityUpdates()
                    + (m.blockedReason() != null ? " blocked=" + m.blockedReason() : ""));
            out.add("Last cast: " + (s.lastResult == null ? "(none)"
                    : s.lastResult.outcome() + " affected=" + s.lastResult.affected()
                    + (s.lastResult.detail() != null ? " detail=" + s.lastResult.detail() : "")
                    + " " + (now - s.lastResultTick) + "t ago"));
            out.add("Next commit allowed in: " + (s.lastReadyAt == Long.MIN_VALUE ? 0 : Math.max(0, s.lastReadyAt - now)) + "t");
        }
        if (server != null) {
            CooldownBook book = SpellCooldownLedger.get(server).book();
            long now = SpellCooldownLedger.clock(server);
            long perfReady = book.performerReadyAt(performerId);
            out.add("EI interval lock: " + (perfReady == Long.MIN_VALUE ? 0 : Math.max(0, perfReady - now)) + "t");
        }
        return out;
    }

    public static int sessionCount() {
        return SESSIONS.size();
    }

    @Nullable
    public static SpellSessionMachine.State stateOf(UUID performerId) {
        Session s = SESSIONS.get(performerId);
        return s == null ? null : s.machine.state();
    }

    // --- Helpers ---

    private static void debug(long now, String fmt, Object... args) {
        if (!configOr(() -> EIServerConfig.IRONS_DEBUG_SPELLS.get(), false)) return;
        if (debugWindowStart == Long.MIN_VALUE || now - debugWindowStart >= 20 || now < debugWindowStart) {
            debugWindowStart = now;
            debugLinesInWindow = 0;
        }
        if (debugLinesInWindow++ >= 16) return; // bounded: at most 16 lines per second
        EffectiveInstrumentsMod.LOGGER.info("[EI spells] " + fmt, args);
    }

    static <T> T configOr(java.util.function.Supplier<T> read, T fallback) {
        try {
            return read.get();
        } catch (IllegalStateException notLoaded) {
            return fallback;
        }
    }

    /** Test hook. */
    static void resetForTests() {
        SESSIONS.clear();
        committing = false;
    }

    private PerformanceSpellScheduler() {}
}

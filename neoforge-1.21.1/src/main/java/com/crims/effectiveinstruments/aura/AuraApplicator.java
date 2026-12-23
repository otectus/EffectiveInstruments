package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.PlayerPerformer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tier-agnostic aura application and cleanup. Both the stationary tier
 * ({@link AuraManager}) and the mobile tier ({@code ImmersiveMelodiesAuraHandler})
 * delegate here so "strongest-wins" effect application, target gathering, and
 * tracked-target cleanup stay in one place.
 *
 * <p>All access occurs on the main server thread (tick handler, enqueueWork
 * packet handlers, Forge events), same as the former in-place implementation
 * on {@link AuraManager}.
 */
public final class AuraApplicator {

    // Cached pet allowlist shared by both tiers (same EIServerConfig.PET_ENTITY_ALLOWLIST
    // source). Invalidated by AuraRegistry.load() via invalidatePetAllowlistCache().
    private static Set<ResourceLocation> cachedPetAllowlist = Set.of();

    /**
     * Apply an aura's effects to all targets in range, updating {@code affectedTargets}
     * with the per-entity effect set so a later {@link #clear} call can strip only what
     * we applied.
     *
     * @param source          the musician
     * @param aura            preset whose effects are applied
     * @param radius          pre-resolved radius in blocks (tiers resolve their own defaults)
     * @param durationTicks   pre-resolved effect duration in ticks
     * @param profile         per-category inclusion + cap + polarity flag
     * @param affectedTargets per-entity-ID map of effects we applied, owned by the caller
     */
    public static void apply(
            ServerPlayer source,
            AuraPreset aura,
            int radius,
            int durationTicks,
            TargetingProfile profile,
            Map<Integer, Set<Holder<MobEffect>>> affectedTargets
    ) {
        // 1.6.0: delegate to the IAuraPerformer-aware overload. The player path
        // is preserved byte-for-byte by routing through PlayerPerformer here.
        // Tier is STATIONARY because callers that want the mobile tier wire
        // ImmersiveMelodiesAuraHandler directly (which now also wraps).
        apply(new PlayerPerformer(source, PerformerTier.STATIONARY),
                aura, radius, durationTicks, profile, affectedTargets);
    }

    /**
     * 1.6.0: generic performer-aware aura application. Any {@link IAuraPerformer}
     * — player or NPC adapter — can drive this entry point. The legacy
     * {@code apply(ServerPlayer, ...)} overload is preserved as a wrapper.
     *
     * <p>For non-player performers the effective radius is scaled by
     * {@code npcs.performerAuraRadiusMultiplier} and any registered
     * {@link com.crims.effectiveinstruments.performer.PerformerRadiusModifier}
     * (e.g., Pehkui scale). The player path is never touched — 1.5.0 parity.
     */
    public static void apply(
            IAuraPerformer performer,
            AuraPreset aura,
            int radius,
            int durationTicks,
            TargetingProfile profile,
            Map<Integer, Set<Holder<MobEffect>>> affectedTargets
    ) {
        // Pre-1.7.0 signature: also mirrors accepted effects into the caller's map.
        applyInternal(performer, aura, radius, durationTicks, profile, affectedTargets::computeIfAbsent);
    }

    /**
     * 1.7.0: apply an aura and record every accepted effect in {@link EffectLedger}.
     * Honors the aura master switch ({@code general.enabled}) and the offensive kill
     * switch here, at the single point every tier, backend, API caller and NPC goes
     * through. Effects a target refuses (immunity, a stronger or longer existing
     * instance) are not recorded.
     *
     * @return number of targets that accepted at least one effect
     */
    public static int apply(IAuraPerformer performer, AuraPreset aura, int radius, int durationTicks,
                            TargetingProfile profile) {
        return applyInternal(performer, aura, radius, durationTicks, profile, null);
    }

    private static int applyInternal(IAuraPerformer performer, AuraPreset aura, int radius, int durationTicks,
                             TargetingProfile profile,
                             @Nullable java.util.function.BiFunction<Integer, java.util.function.Function<Integer, Set<Holder<MobEffect>>>, Set<Holder<MobEffect>>> mirror) {
        if (!EIServerConfig.aurasEnabledSafe()) return 0;
        if (aura.isOffensive() && !EIServerConfig.safe(EIServerConfig.OFFENSIVE_AURAS_ENABLED, Boolean.TRUE)) return 0;
        if (aura.effects().isEmpty()) return 0;
        int effectiveRadius = computeEffectiveRadius(performer, radius);
        if (!performer.isPlayer()) {
            // 1.7.0: npcs.maxTargetsPerTickPerPerformer bounds every NPC performer.
            int npcCap = EIServerConfig.safe(EIServerConfig.NPCS_MAX_TARGETS_PER_TICK_PER_PERFORMER, 16);
            if (npcCap < profile.maxTargetsPerTick()) {
                profile = new TargetingProfile(profile.allowedCategories(), npcCap, profile.offensive());
            }
        }
        List<LivingEntity> targets = gatherTargets(performer, effectiveRadius, profile);
        boolean offensive = aura.isOffensive();
        java.util.UUID performerId = performer.entity().getUUID();
        com.crims.effectiveinstruments.config.OverwritePolicy policy =
                EIServerConfig.safe(EIServerConfig.EFFECT_OVERWRITE_POLICY,
                        com.crims.effectiveinstruments.config.OverwritePolicy.REFRESH_TIES);
        int affected = 0;
        for (LivingEntity target : targets) {
            boolean any = false;
            for (AuraPreset.EffectEntry entry : aura.effects()) {
                MobEffectInstance existing = target.getEffect(entry.effect());
                boolean allowed = existing == null
                        || policy.shouldOverwrite(existing.getAmplifier(), entry.amplifier())
                        || EffectLedger.holds(performerId, target, entry.effect());
                if (EffectLedger.apply(performerId, target, entry.effect(), entry.amplifier(), durationTicks,
                        !offensive, allowed)) {
                    any = true;
                    if (mirror != null) mirror.apply(target.getId(), k -> new HashSet<>()).add(entry.effect());
                }
            }
            if (any) affected++;
        }
        return affected;
    }

    /**
     * Pre-1.7.0 cleanup (kept for API compatibility). 1.7.0 internals release through
     * {@link EffectLedger#release}, which also restores surviving contributions.
     * Strip effects matching {@code oldAura} from all tracked targets.
     * Only removes effects that look like ours: matching ambient polarity +
     * matching amplifier + remaining duration ≤ {@code maxExpectedDuration}.
     * The ambient check is polarity-aware — positive auras apply with
     * {@code ambient=true}, offensive auras with {@code ambient=false}, so
     * the strip-only-our-effects contract still holds on both sides. Stronger
     * or longer effects from other sources are preserved.
     */
    public static void clear(
            ServerLevel level,
            @Nullable AuraPreset oldAura,
            int maxExpectedDuration,
            Map<Integer, Set<Holder<MobEffect>>> affectedTargets
    ) {
        if (affectedTargets.isEmpty() || oldAura == null) return;

        Map<Holder<MobEffect>, Integer> ourEffects = new HashMap<>();
        for (AuraPreset.EffectEntry entry : oldAura.effects()) {
            ourEffects.put(entry.effect(), entry.amplifier());
        }
        boolean expectAmbient = !oldAura.isOffensive();

        for (Map.Entry<Integer, Set<Holder<MobEffect>>> entry : affectedTargets.entrySet()) {
            Entity entity = level.getEntity(entry.getKey());
            if (!(entity instanceof LivingEntity living)) continue;

            for (Holder<MobEffect> effect : entry.getValue()) {
                Integer ourAmplifier = ourEffects.get(effect);
                if (ourAmplifier == null) continue;

                MobEffectInstance current = living.getEffect(effect);
                if (current == null) continue;

                if (current.isAmbient() == expectAmbient
                        && current.getAmplifier() == ourAmplifier
                        && current.getDuration() <= maxExpectedDuration) {
                    living.removeEffect(effect);
                }
            }
        }

        affectedTargets.clear();
    }

    /**
     * Unified target gatherer. 1.7.0: delegates to {@link AuraTargetResolver}, the
     * same resolver the native spell hooks use, so both paths share one set of
     * rules — MUSICIAN/OWN_PET are polarity-enforced (positive includes, offensive
     * excludes), ignored entities are excluded from both polarities, offensive
     * auras respect scoreboard friendly-fire and server PvP, and every other
     * category is profile-gated.
     *
     * <p>Ordering: category priority (musician → own pets → other players → other
     * players' pets → villagers → iron golems → passive → hostile), ties broken by
     * distance and then UUID so a small cap covers the intuitively-important targets
     * first and the same scene always yields the same set.
     */
    private static List<LivingEntity> gatherTargets(
            IAuraPerformer performer, int radius, TargetingProfile profile
    ) {
        return AuraTargetResolver.gather(performer, radius, profile, cachedPetAllowlist);
    }

    /** Cached pet-type allowlist (config-driven) for callers outside this class. */
    public static Set<ResourceLocation> petAllowlist() {
        return cachedPetAllowlist;
    }

    /**
     * Applies an aura effect under the configured
     * {@link com.crims.effectiveinstruments.config.OverwritePolicy}. Never removes
     * effects we didn't apply; cleanup is the job of {@link #clear}.
     *
     * <p>Positive auras use {@code ambient=true} so they produce subtle particles
     * on friendly targets. Offensive auras use {@code ambient=false} so hostile
     * mobs display normal (visible) particle plumes — users need a visual cue
     * that the debuff landed, otherwise offensive auras feel broken.
     *
     * @return true if the effect was actually applied
     */
    static boolean applyEffectSafely(
            LivingEntity target, Holder<MobEffect> effect, int amplifier, int duration, boolean offensive
    ) {
        MobEffectInstance existing = target.getEffect(effect);
        com.crims.effectiveinstruments.config.OverwritePolicy policy =
                EIServerConfig.EFFECT_OVERWRITE_POLICY.get();
        if (existing != null && !policy.shouldOverwrite(existing.getAmplifier(), amplifier)) {
            return false;
        }
        target.addEffect(new MobEffectInstance(
                effect, duration, amplifier,
                !offensive, // ambient: true for positive (subtle), false for offensive (visible particles)
                true,       // visible
                true        // show icon
        ));
        return true;
    }

    /** Refresh the cached pet-type allowlist from config. Called by AuraRegistry.load(). */
    public static void invalidatePetAllowlistCache() {
        cachedPetAllowlist = EIServerConfig.PET_ENTITY_ALLOWLIST.get().stream()
                .map(ResourceLocation::parse)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 1.6.0: non-player performers get their aura radius scaled by the global
     * {@code npcs.performerAuraRadiusMultiplier} (default 0.75) and any
     * registered {@link com.crims.effectiveinstruments.performer.PerformerRadiusModifier}
     * (Pehkui scale, future hooks). Player path is byte-identical to 1.5.0.
     * Result is clamped to [1, 64] — matching the existing radius parse range.
     */
    /** 1.7.0: the radius an aura really covers for this performer (also used for its particles). */
    public static int effectiveRadius(IAuraPerformer performer, int baseRadius) {
        return computeEffectiveRadius(performer, baseRadius);
    }

    private static int computeEffectiveRadius(IAuraPerformer performer, int baseRadius) {
        if (performer.isPlayer()) return baseRadius;
        double mult;
        try {
            mult = EIServerConfig.NPCS_PERFORMER_AURA_RADIUS_MULTIPLIER.get();
        } catch (IllegalStateException ignored) {
            mult = 0.75; // SERVER config not loaded — use spec default
        }
        mult *= com.crims.effectiveinstruments.performer.PerformerRadiusModifier.Registry.applyAll(performer);
        if (!Double.isFinite(mult) || mult <= 0) mult = 1.0;
        int scaled = (int) Math.round(baseRadius * mult);
        return Math.max(1, Math.min(64, scaled));
    }

    private AuraApplicator() {}
}

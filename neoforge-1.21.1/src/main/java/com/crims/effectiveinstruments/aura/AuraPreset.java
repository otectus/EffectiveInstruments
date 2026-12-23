package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.config.EIServerConfig;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One aura preset.
 *
 * <p>1.7.0 adds two components:
 * <ul>
 *   <li>{@link #action} — what the aura does. {@link AuraAction.LegacyEffects} keeps the
 *       pre-1.7.0 mob-effect behavior and mirrors {@link #effects}; a
 *       {@link AuraAction.SpellCast} preset has an <b>empty</b> {@link #effects} list, so
 *       the legacy application and cleanup paths ({@link AuraApplicator#apply},
 *       {@link AuraApplicator#clear}) can never touch it.</li>
 *   <li>{@link #meta} — load-time provenance used by the replacement layer.</li>
 * </ul>
 *
 * <p>{@link AuraRegistry#getById} returns the <em>effective</em> preset for the
 * running server: an untouched shipped default whose action was replaced in memory
 * by its catalog spell carries {@code SpellCast} here, while the file on disk (and
 * {@link AuraRegistry#getSourceById}) still holds the legacy definition.
 */
public record AuraPreset(
        String id,
        Component displayName,
        Component description,
        int color,
        List<EffectEntry> effects,
        int defaultDurationTicks,
        int radiusOverride,
        boolean enabled,
        int sortOrder,
        @Nullable ResourceLocation iconTexture,
        @Nullable ResourceLocation selectedIconTexture,
        Set<BuffTier> supportedTiers,
        boolean showInSelector,
        Polarity polarity,
        AuraAction action,
        PresetMetadata meta
) {
    public record EffectEntry(
            Holder<MobEffect> effect,
            int amplifier
    ) {}

    public AuraPreset {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(meta, "meta");
        effects = List.copyOf(effects);
    }

    /**
     * Pre-1.7.0 shape: a legacy mob-effect preset. Kept so code-defined presets and
     * tests don't need to spell out an action.
     */
    public AuraPreset(
            String id, Component displayName, Component description, int color,
            List<EffectEntry> effects, int defaultDurationTicks, int radiusOverride,
            boolean enabled, int sortOrder,
            @Nullable ResourceLocation iconTexture, @Nullable ResourceLocation selectedIconTexture,
            Set<BuffTier> supportedTiers, boolean showInSelector, Polarity polarity
    ) {
        this(id, displayName, description, color, effects, defaultDurationTicks, radiusOverride,
                enabled, sortOrder, iconTexture, selectedIconTexture, supportedTiers, showInSelector,
                polarity, new AuraAction.LegacyEffects(effects), PresetMetadata.CODE_DEFINED);
    }

    /** Convenience — true when this preset inflicts debuffs on foes. */
    public boolean isOffensive() {
        return polarity == Polarity.NEGATIVE;
    }

    /** True when this preset performs a native spell instead of refreshing mob effects. */
    public boolean isSpell() {
        return action instanceof AuraAction.SpellCast;
    }

    /** The spell action, or {@code null} for legacy presets. */
    @Nullable
    public AuraAction.SpellCast spellAction() {
        return action instanceof AuraAction.SpellCast s ? s : null;
    }

    /**
     * Copy with a different effective action. Spell actions clear {@link #effects}
     * so legacy application/cleanup can never act on a spell preset.
     */
    public AuraPreset withAction(AuraAction newAction, Component newDescription,
                                 @Nullable ResourceLocation newIcon, @Nullable ResourceLocation newSelectedIcon) {
        List<EffectEntry> newEffects = newAction instanceof AuraAction.LegacyEffects le ? le.effects() : List.of();
        return new AuraPreset(id, displayName, newDescription, color, newEffects, defaultDurationTicks,
                radiusOverride, enabled, sortOrder, newIcon, newSelectedIcon, supportedTiers,
                showInSelector, polarity, newAction, meta);
    }

    /**
     * Returns the effective radius for this aura.
     * If the JSON specifies a non-negative radius (0+), use it; otherwise fall back to the global TOML default.
     * Note: the global default is the <b>stationary</b> radius; the mobile tick handler
     * resolves {@code -1} against its own {@code MOBILE_DEFAULT_RADIUS} instead of calling
     * this helper. Spell presets use the native spell geometry instead (EI may only
     * shrink it) — see {@code PerformanceSpellScheduler}.
     */
    public int getEffectiveRadius() {
        if (radiusOverride >= 0) {
            return radiusOverride;
        }
        return EIServerConfig.DEFAULT_RADIUS.get();
    }

    /**
     * Returns the effect duration. The JSON value is the single source of truth.
     * For spell presets this is only the NPC performance length — warmup, cooldown,
     * field lifetime and native status-effect durations are separate and native.
     */
    public int getEffectiveDuration() {
        return defaultDurationTicks;
    }

    /** True if this preset may be applied from the given tier. */
    public boolean supports(BuffTier tier) {
        return supportedTiers.contains(tier);
    }

    /**
     * Back-compat factory used by loaders that haven't been taught about tiers yet (notably
     * {@link AuraJsonLoader} when a JSON file omits the {@code tiers} field). Defaults to a
     * stationary-only, selector-visible preset — matches pre-1.3.0 behavior exactly.
     */
    public static AuraPreset stationaryOnly(
            String id,
            Component displayName,
            Component description,
            int color,
            List<EffectEntry> effects,
            int defaultDurationTicks,
            int radiusOverride,
            boolean enabled,
            int sortOrder,
            @Nullable ResourceLocation iconTexture,
            @Nullable ResourceLocation selectedIconTexture
    ) {
        return new AuraPreset(
                id, displayName, description, color, effects,
                defaultDurationTicks, radiusOverride, enabled, sortOrder,
                iconTexture, selectedIconTexture,
                EnumSet.of(BuffTier.STATIONARY),
                true,
                Polarity.POSITIVE
        );
    }
}

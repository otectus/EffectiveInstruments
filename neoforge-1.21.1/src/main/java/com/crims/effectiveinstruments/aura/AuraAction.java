package com.crims.effectiveinstruments.aura;

import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Provider-neutral description of what an aura <em>does</em> (schema v3).
 *
 * <ul>
 *   <li>{@link LegacyEffects} — the pre-1.7.0 behavior: refresh a list of mob
 *       effects on every admitted target while the music plays. A preset file
 *       without an {@code action} object is always this variant.</li>
 *   <li>{@link SpellCast} — ask an optional spell provider (today: Iron's Spells
 *       'n Spellbooks) to perform one registered native spell per committed cast,
 *       driven by the performance scheduler.</li>
 * </ul>
 *
 * <p>Common code stores only strings, resource ids and primitives here. Provider
 * classes are resolved exclusively inside {@code compat/<modid>/}.
 */
public sealed interface AuraAction permits AuraAction.LegacyEffects, AuraAction.SpellCast {

    /** JSON {@code action.type} discriminator. */
    String type();

    /** True for the legacy mob-effect payload. */
    default boolean isLegacy() {
        return this instanceof LegacyEffects;
    }

    /** Mob effects refreshed on admitted targets. Empty list = an action-less, inert preset. */
    record LegacyEffects(List<AuraPreset.EffectEntry> effects) implements AuraAction {
        public static final String TYPE = "effects";

        public LegacyEffects {
            effects = List.copyOf(effects);
        }

        @Override
        public String type() {
            return TYPE;
        }
    }

    /**
     * One native spell per committed cast.
     *
     * @param provider             provider id; {@link #PROVIDER_IRONS} is the only one shipped
     * @param spellId              registry id of the native spell
     * @param spellLevel           requested native level; clamped to the spell's legal range at cast time
     * @param placement            where the cast is centered
     * @param minimumIntervalTicks extra EI rate limit between commits of this action, or
     *                             {@code 0} to use the tier default; native cooldowns always apply on top
     */
    record SpellCast(String provider, ResourceLocation spellId, int spellLevel,
                     Placement placement, int minimumIntervalTicks) implements AuraAction {
        /** Iron's Spells 'n Spellbooks provider id (= its mod id). */
        public static final String PROVIDER_IRONS = "irons_spellbooks";
        /** JSON {@code action.type} value for an Iron's spell request. */
        public static final String TYPE_IRONS = "irons_spell";

        public SpellCast {
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(spellId, "spellId");
            Objects.requireNonNull(placement, "placement");
        }

        @Override
        public String type() {
            return TYPE_IRONS;
        }
    }

    /** Cast placement. Neither variant uses a cursor raycast while an instrument screen is open. */
    enum Placement {
        /** Centered on the performer at completion (radial waves, Fortify, Cleanse). */
        PERFORMER,
        /** On valid ground under the performer at completion (Healing Circle, Earthquake, Poison Splash). */
        PERFORMER_GROUND;

        public static Placement fromJson(String raw) {
            if (raw == null) return null;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "PERFORMER" -> PERFORMER;
                case "PERFORMER_GROUND", "GROUND" -> PERFORMER_GROUND;
                default -> null;
            };
        }
    }
}

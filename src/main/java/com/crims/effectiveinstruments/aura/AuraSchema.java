package com.crims.effectiveinstruments.aura;

/**
 * Central schema version constants for the mod's JSON data files.
 * Bump {@link #CURRENT_VERSION} whenever a backwards-incompatible field is
 * added or semantics change; the loaders will then surface a migration
 * boundary instead of silently interpreting old data under new rules.
 */
public final class AuraSchema {
    /**
     * Current schema version for aura preset JSON and instrument mapping JSON.
     * <ul>
     *   <li>v1 (1.0.0 – 1.3.x) — positive-only presets, string-form mobile mapping.</li>
     *   <li>v2 (1.4.0+) — adds optional {@code "polarity"} field to presets and
     *       accepts object-form entries in {@code mobile_instrument_auras.json}
     *       (for the offensive-aura allow-list). Both additions are backwards-
     *       compatible: v1 files load unchanged.</li>
     *   <li>v3 (1.7.0+) — adds the optional {@code "action"} object (a native spell
     *       request, e.g. {@code {"type": "irons_spell", "spell": "irons_spellbooks:healing_circle"}}),
     *       the optional per-preset {@code "provider"} choice, and the generator's
     *       {@code "_provenance"} block. A preset with an action needs no
     *       {@code effects}; a preset with both an action and effects is rejected as
     *       ambiguous. v1/v2 files load unchanged (missing {@code action} = the
     *       legacy {@code effects} payload).</li>
     * </ul>
     *
     * <p>Generated legacy default files keep declaring v2 (they use no v3 field
     * except {@code _provenance}, which older loaders ignore), so a downgrade to
     * 1.6.0 still reads them.
     */
    public static final int CURRENT_VERSION = 3;

    /** Version written into generated legacy-effect default presets. */
    public static final int GENERATED_LEGACY_VERSION = 2;

    /**
     * Version written into generated default instrument mapping files that use no
     * 1.8.0 pattern fields. Keeping default mapping exports at v2 preserves
     * downgrade compatibility; loaders accept up to {@link #MAPPING_SUPPORTED_VERSION}.
     */
    public static final int MAPPING_VERSION = 2;

    /**
     * Highest {@code schemaVersion} accepted in instrument mapping JSON (1.8.0 adds
     * optional melodic pattern invocation fields: {@code activationPolicy},
     * {@code unverifiedFallback}, {@code hintVisibility}, {@code latchScope},
     * {@code noteDomain}, {@code patterns}, and {@code generatePatterns}).
     */
    public static final int MAPPING_SUPPORTED_VERSION = 3;

    /** JSON field key used in both aura presets and the instrument mapping. */
    public static final String FIELD = "schemaVersion";

    private AuraSchema() {}
}

package com.crims.effectiveinstruments.aura;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Load-time facts about where a preset came from. Carried on {@link AuraPreset}
 * so the 1.7.0 replacement layer can make its decision from the as-loaded file
 * without re-reading it, and so diagnostics can explain that decision.
 *
 * @param schemaVersion             declared {@code schemaVersion} (missing = 1)
 * @param providerOverride          explicit per-preset {@code "provider"} choice
 * @param gameplayFingerprint       {@link GameplayFingerprint#of canonical} fingerprint of the file
 * @param declaredFingerprintDigest {@code _provenance.gameplayFingerprint} written by the
 *                                  generator, or {@code null} for files without provenance
 * @param descriptionIsDefault      description still equals the shipped default text
 * @param iconIsDefault             icon still points at the shipped default texture
 */
public record PresetMetadata(
        int schemaVersion,
        ProviderOverride providerOverride,
        String gameplayFingerprint,
        @Nullable String declaredFingerprintDigest,
        boolean descriptionIsDefault,
        boolean iconIsDefault
) {
    /** Metadata for presets built in code (tests, legacy factories). */
    public static final PresetMetadata CODE_DEFINED =
            new PresetMetadata(AuraSchema.CURRENT_VERSION, ProviderOverride.NONE, "", null, false, false);

    /**
     * Explicit per-preset provider choice ({@code "provider"} JSON field, schema v3).
     * Survives upgrades because it lives in the author's own file.
     */
    public enum ProviderOverride {
        /** No explicit choice — follow the server's {@code providerMode}. */
        NONE,
        /** Never replace this preset with a spell, even if it is an untouched shipped default. */
        LEGACY,
        /** Opt a customized shipped preset back into its catalog spell replacement. */
        IRON_SPELLS;

        @Nullable
        public static ProviderOverride fromJson(@Nullable String raw) {
            if (raw == null) return NONE;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "", "auto", "default" -> NONE;
                case "legacy", "effects" -> LEGACY;
                case "irons_spells", "iron_spells", "irons_spellbooks" -> IRON_SPELLS;
                default -> null;
            };
        }
    }
}

package com.crims.effectiveinstruments.spell;

/**
 * Server-wide spell provider selection ({@code ironsSpellbooks.providerMode}).
 */
public enum SpellProviderMode {
    /**
     * Use the validated Iron's provider for eligible shipped defaults when it is
     * available; fall back to the legacy effect auras when the provider is absent or
     * incompatible. A disabled spell or a denied cast never falls back.
     */
    AUTO,
    /** Legacy potion-effect auras only. Explicit spell-only presets are unavailable. */
    LEGACY,
    /**
     * Require the Iron's provider for eligible defaults. When it is absent or
     * incompatible those auras are shown as unavailable instead of silently reverting.
     */
    IRON_SPELLS
}

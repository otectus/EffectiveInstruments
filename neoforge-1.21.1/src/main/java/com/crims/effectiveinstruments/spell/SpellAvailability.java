package com.crims.effectiveinstruments.spell;

/**
 * Why a spell-backed aura can or cannot run. Each value carries the translation
 * key the client UI shows; provider-unavailable, spell-disabled and cast-denied
 * are deliberately distinct so none of them can trigger a legacy-effect fallback
 * that would bypass the restriction.
 */
public enum SpellAvailability {
    AVAILABLE("spell.effectiveinstruments.availability.available"),
    /** Iron's absent, unsupported version, or its hooks failed to apply. */
    PROVIDER_UNAVAILABLE("spell.effectiveinstruments.availability.provider_unavailable"),
    /** Server chose providerMode=LEGACY; explicit spell presets cannot run. */
    PROVIDER_DISABLED("spell.effectiveinstruments.availability.provider_disabled"),
    /** The registry id does not resolve to a registered spell (or resolves to the "none" spell). */
    UNKNOWN_SPELL("spell.effectiveinstruments.availability.unknown_spell"),
    /** Registered, but no reviewed EI adapter exists for it — never auto-cast without inspection. */
    NO_ADAPTER("spell.effectiveinstruments.availability.no_adapter"),
    /** The spell is disabled in Iron's (server) spell configuration. */
    SPELL_DISABLED("spell.effectiveinstruments.availability.spell_disabled");

    private final String translationKey;

    SpellAvailability(String translationKey) {
        this.translationKey = translationKey;
    }

    public String translationKey() {
        return translationKey;
    }

    public boolean available() {
        return this == AVAILABLE;
    }
}

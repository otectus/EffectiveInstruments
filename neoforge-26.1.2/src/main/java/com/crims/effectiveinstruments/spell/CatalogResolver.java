package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.aura.PresetMetadata;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Pure decision table of the 1.7.0 in-memory replacement layer: given the
 * as-loaded facts of one preset, the server's provider mode and the live
 * provider, decide the preset's <em>effective</em> action and availability.
 *
 * <p>Rules, in order:
 * <ol>
 *   <li>A preset that explicitly declares a spell action is a custom spell preset.
 *       It runs only through the provider: unavailable when the provider is absent,
 *       incompatible or disabled by {@code providerMode=LEGACY}. No fallback effects
 *       are invented for it.</li>
 *   <li>A preset that is not in the shipped catalog keeps its legacy effects.</li>
 *   <li>An explicit {@code "provider": "legacy"} in the file always keeps legacy.</li>
 *   <li>{@code providerMode=LEGACY} keeps legacy; so does
 *       {@code replaceBuiltInDefaults=false} unless the file opts in explicitly.</li>
 *   <li>Only an untouched shipped gameplay definition — or a customized one that
 *       opts in with {@code "provider": "irons_spells"} — is eligible.</li>
 *   <li>Eligible + provider unavailable: AUTO falls back to legacy, IRON_SPELLS
 *       shows the aura as unavailable.</li>
 *   <li>Eligible + provider available: the catalog spell is the effective action,
 *       with whatever availability the provider reports for it (a disabled spell is
 *       shown as unavailable and is <b>never</b> substituted by a legacy effect).</li>
 * </ol>
 */
public final class CatalogResolver {

    /** Where a preset's effective action came from. */
    public enum Kind {
        /** Legacy mob-effect payload (as loaded). */
        LEGACY,
        /** Untouched (or opted-in) shipped default, replaced in memory by its catalog spell. */
        CATALOG_SPELL,
        /** Author-declared spell action (schema v3 {@code action}). */
        CUSTOM_SPELL
    }

    /** As-loaded gameplay state of a shipped preset id. */
    public enum ShippedState {
        NOT_SHIPPED,
        /** Gameplay fingerprint equals a recognized shipped default. */
        UNTOUCHED,
        /** Shipped id whose gameplay fields were edited (or whose provenance is ambiguous). */
        CUSTOMIZED
    }

    /** Operator-facing explanation of a decision. */
    public enum Explanation {
        CUSTOM_LEGACY("custom preset: keeps its own effects"),
        CATALOG_SPELL("untouched shipped default: replaced in memory by its catalog spell"),
        CATALOG_SPELL_OPT_IN("customized shipped preset opted in with \"provider\": \"irons_spells\""),
        CUSTOM_SPELL("explicit spell action declared by the preset"),
        OVERRIDE_LEGACY("preset file declares \"provider\": \"legacy\""),
        MODE_LEGACY("server providerMode=LEGACY"),
        REPLACEMENT_DISABLED("server replaceBuiltInDefaults=false"),
        CUSTOMIZED("gameplay fields differ from every recognized shipped default: kept as authored"),
        PROVIDER_FALLBACK("Iron's spell provider unavailable: AUTO uses the legacy effects"),
        PROVIDER_REQUIRED("providerMode=IRON_SPELLS but the Iron's spell provider is unavailable"),
        POLARITY_MISMATCH("opt-in ignored: preset polarity does not match its catalog spell");

        private final String detail;

        Explanation(String detail) {
            this.detail = detail;
        }

        public String detail() {
            return detail;
        }
    }

    /**
     * As-loaded facts of one preset.
     *
     * @param id                 preset id
     * @param polarity           declared polarity
     * @param shippedState       comparison with the shipped defaults
     * @param override           explicit per-preset provider choice
     * @param declaredSpellId    spell id of an explicit spell action, or {@code null}
     * @param declaredSpellLevel requested level of the explicit action
     * @param declaredPlacement  placement name of the explicit action, or {@code null}
     */
    public record Facts(String id, Polarity polarity, ShippedState shippedState,
                        PresetMetadata.ProviderOverride override,
                        @Nullable String declaredSpellId, int declaredSpellLevel,
                        @Nullable String declaredPlacement) {}

    /** The live provider as the resolver needs it. */
    public interface ProviderView {
        boolean available();

        SpellCheck check(String spellId, int level);

        ProviderView ABSENT = new ProviderView() {
            @Override
            public boolean available() {
                return false;
            }

            @Override
            public SpellCheck check(String spellId, int level) {
                return SpellCheck.of(SpellAvailability.PROVIDER_UNAVAILABLE, "provider absent");
            }
        };
    }

    /**
     * Decision for one preset.
     *
     * @param kind         effective action source
     * @param spellId      effective spell id for spell kinds, else {@code null}
     * @param level        effective requested level for spell kinds
     * @param availability whether the effective action can run
     * @param explanation  why
     * @param detail       provider detail for unavailability (bounded), may be empty
     */
    public record Resolution(Kind kind, @Nullable String spellId, int level,
                             SpellAvailability availability, Explanation explanation, String detail) {
        public boolean isSpell() {
            return kind != Kind.LEGACY;
        }
    }

    public static Resolution resolve(Facts f, SpellProviderMode mode, boolean replaceBuiltInDefaults,
                                     ProviderView provider) {
        // 1. Explicit spell action.
        if (f.declaredSpellId() != null) {
            int level = Math.max(1, f.declaredSpellLevel());
            if (mode == SpellProviderMode.LEGACY) {
                return new Resolution(Kind.CUSTOM_SPELL, f.declaredSpellId(), level,
                        SpellAvailability.PROVIDER_DISABLED, Explanation.CUSTOM_SPELL, "providerMode=LEGACY");
            }
            if (!provider.available()) {
                return new Resolution(Kind.CUSTOM_SPELL, f.declaredSpellId(), level,
                        SpellAvailability.PROVIDER_UNAVAILABLE, Explanation.CUSTOM_SPELL, "");
            }
            SpellCheck check = provider.check(f.declaredSpellId(), level);
            if (check.availability().available()) {
                // A reviewed adapter is polarity- and placement-specific: a support
                // spell declared offensive (or a placed field declared at the
                // performer) would execute with the wrong targeting contract.
                boolean wantSupport = f.polarity() == Polarity.POSITIVE;
                if (check.support() != null && check.support() != wantSupport) {
                    return new Resolution(Kind.CUSTOM_SPELL, f.declaredSpellId(), level,
                            SpellAvailability.NO_ADAPTER, Explanation.CUSTOM_SPELL,
                            "adapter is " + (check.support() ? "support" : "offensive")
                                    + " but the preset polarity is " + f.polarity());
                }
                if (check.placement() != null && f.declaredPlacement() != null
                        && !check.placement().equals(f.declaredPlacement())) {
                    return new Resolution(Kind.CUSTOM_SPELL, f.declaredSpellId(), level,
                            SpellAvailability.NO_ADAPTER, Explanation.CUSTOM_SPELL,
                            "adapter requires placement " + check.placement()
                                    + " but the preset declares " + f.declaredPlacement());
                }
            }
            return new Resolution(Kind.CUSTOM_SPELL, f.declaredSpellId(), level, check.availability(),
                    Explanation.CUSTOM_SPELL, nullToEmpty(check.detail()));
        }

        // 2. Not part of the shipped catalog.
        Optional<DefaultSpellCatalog.CatalogSpell> catalog = f.shippedState() == ShippedState.NOT_SHIPPED
                ? Optional.empty()
                : DefaultSpellCatalog.spellFor(f.id());
        if (catalog.isEmpty()) {
            return legacy(Explanation.CUSTOM_LEGACY);
        }
        DefaultSpellCatalog.CatalogSpell spell = catalog.get();

        // 3-4. Explicit opt-outs and server switches.
        if (f.override() == PresetMetadata.ProviderOverride.LEGACY) return legacy(Explanation.OVERRIDE_LEGACY);
        if (mode == SpellProviderMode.LEGACY) return legacy(Explanation.MODE_LEGACY);
        boolean optIn = f.override() == PresetMetadata.ProviderOverride.IRON_SPELLS;
        if (!replaceBuiltInDefaults && !optIn) return legacy(Explanation.REPLACEMENT_DISABLED);

        // 5. Eligibility.
        boolean untouched = f.shippedState() == ShippedState.UNTOUCHED;
        if (!untouched && !optIn) return legacy(Explanation.CUSTOMIZED);
        boolean polarityMatches = spell.support() == (f.polarity() == Polarity.POSITIVE);
        if (!polarityMatches) return legacy(Explanation.POLARITY_MISMATCH);
        Explanation why = untouched ? Explanation.CATALOG_SPELL : Explanation.CATALOG_SPELL_OPT_IN;

        // 6. Provider availability.
        if (!provider.available()) {
            if (mode == SpellProviderMode.AUTO) return legacy(Explanation.PROVIDER_FALLBACK);
            return new Resolution(Kind.CATALOG_SPELL, spell.spellId(), DefaultSpellCatalog.DEFAULT_SPELL_LEVEL,
                    SpellAvailability.PROVIDER_UNAVAILABLE, Explanation.PROVIDER_REQUIRED, "");
        }

        // 7. Spell-level availability — honored, never substituted.
        SpellCheck check = provider.check(spell.spellId(), DefaultSpellCatalog.DEFAULT_SPELL_LEVEL);
        return new Resolution(Kind.CATALOG_SPELL, spell.spellId(), DefaultSpellCatalog.DEFAULT_SPELL_LEVEL,
                check.availability(), why, nullToEmpty(check.detail()));
    }

    private static Resolution legacy(Explanation why) {
        return new Resolution(Kind.LEGACY, null, 0, SpellAvailability.AVAILABLE, why, "");
    }

    private static String nullToEmpty(@Nullable String s) {
        return s == null ? "" : s;
    }

    private CatalogResolver() {}
}

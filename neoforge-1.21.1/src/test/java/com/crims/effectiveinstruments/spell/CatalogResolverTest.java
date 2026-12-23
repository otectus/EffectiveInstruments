package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.aura.PresetMetadata.ProviderOverride;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Provider selection and the in-memory replacement decision table
 * ({@link CatalogResolver}) — production code, fake provider.
 */
class CatalogResolverTest {

    /** Fake provider: available with every curated spell enabled, optionally some disabled. */
    private record FakeProvider(boolean available, Map<String, SpellAvailability> overrides)
            implements CatalogResolver.ProviderView {
        @Override
        public SpellCheck check(String spellId, int level) {
            SpellAvailability a = overrides.getOrDefault(spellId,
                    DefaultSpellCatalog.CatalogSpell.bySpellId(spellId).isPresent()
                            ? SpellAvailability.AVAILABLE : SpellAvailability.NO_ADAPTER);
            DefaultSpellCatalog.CatalogSpell s = DefaultSpellCatalog.CatalogSpell.bySpellId(spellId).orElse(null);
            return new SpellCheck(a, 1, 10, s == null ? null : s.support(),
                    s == null ? null : (s.groundPlaced() ? "PERFORMER_GROUND" : "PERFORMER"), null);
        }
    }

    private static final FakeProvider PRESENT = new FakeProvider(true, Map.of());
    private static final CatalogResolver.ProviderView ABSENT = CatalogResolver.ProviderView.ABSENT;

    private static CatalogResolver.Facts shipped(String id, Polarity pol, CatalogResolver.ShippedState state,
                                                 ProviderOverride o) {
        return new CatalogResolver.Facts(id, pol, state, o, null, 0, null);
    }

    private static CatalogResolver.Facts untouched(String id, Polarity pol) {
        return shipped(id, pol, CatalogResolver.ShippedState.UNTOUCHED, ProviderOverride.NONE);
    }

    @Test
    void autoWithoutProviderUsesLegacy() {
        CatalogResolver.Resolution r = CatalogResolver.resolve(untouched("zephyrs_blessing", Polarity.POSITIVE),
                SpellProviderMode.AUTO, true, ABSENT);
        assertEquals(CatalogResolver.Kind.LEGACY, r.kind());
        assertEquals(CatalogResolver.Explanation.PROVIDER_FALLBACK, r.explanation());
    }

    @Test
    void autoWithProviderReplacesEveryEligibleDefault() {
        for (DefaultSpellCatalog.InstrumentPair pair : DefaultSpellCatalog.pairs()) {
            CatalogResolver.Resolution pos = CatalogResolver.resolve(untouched(pair.positiveAuraId(), Polarity.POSITIVE),
                    SpellProviderMode.AUTO, true, PRESENT);
            CatalogResolver.Resolution off = CatalogResolver.resolve(untouched(pair.offensiveAuraId(), Polarity.NEGATIVE),
                    SpellProviderMode.AUTO, true, PRESENT);
            assertEquals(CatalogResolver.Kind.CATALOG_SPELL, pos.kind(), pair.positiveAuraId());
            assertEquals(CatalogResolver.Kind.CATALOG_SPELL, off.kind(), pair.offensiveAuraId());
            assertEquals(pair.positiveSpell().spellId(), pos.spellId());
            assertEquals(pair.offensiveSpell().spellId(), off.spellId());
            assertTrue(pos.availability().available());
            assertTrue(off.availability().available());
        }
    }

    @Test
    void legacyModeRestoresOriginalBehaviorAndDisablesExplicitSpells() {
        assertEquals(CatalogResolver.Kind.LEGACY, CatalogResolver.resolve(untouched("bloom_veil", Polarity.POSITIVE),
                SpellProviderMode.LEGACY, true, PRESENT).kind());
        CatalogResolver.Resolution custom = CatalogResolver.resolve(new CatalogResolver.Facts("sanctuary", Polarity.POSITIVE,
                CatalogResolver.ShippedState.NOT_SHIPPED, ProviderOverride.NONE, "irons_spellbooks:healing_circle", 1,
                "PERFORMER_GROUND"), SpellProviderMode.LEGACY, true, PRESENT);
        assertEquals(CatalogResolver.Kind.CUSTOM_SPELL, custom.kind());
        assertEquals(SpellAvailability.PROVIDER_DISABLED, custom.availability());
    }

    @Test
    void ironSpellsWithoutProviderIsVisiblyUnavailable() {
        CatalogResolver.Resolution r = CatalogResolver.resolve(untouched("earth_tremor", Polarity.NEGATIVE),
                SpellProviderMode.IRON_SPELLS, true, ABSENT);
        assertEquals(CatalogResolver.Kind.CATALOG_SPELL, r.kind(), "no silent revert");
        assertEquals(SpellAvailability.PROVIDER_UNAVAILABLE, r.availability());
    }

    @Test
    void disabledSpellIsHonoredNeverSubstituted() {
        FakeProvider disabled = new FakeProvider(true,
                Map.of("irons_spellbooks:shockwave", SpellAvailability.SPELL_DISABLED));
        CatalogResolver.Resolution r = CatalogResolver.resolve(untouched("battle_fanfare", Polarity.NEGATIVE),
                SpellProviderMode.AUTO, true, disabled);
        assertEquals(CatalogResolver.Kind.CATALOG_SPELL, r.kind(), "a disabled spell must not fall back to legacy");
        assertEquals(SpellAvailability.SPELL_DISABLED, r.availability());
    }

    @Test
    void customizedShippedPresetKeepsItsEffectsUnlessItOptsIn() {
        CatalogResolver.Facts customized = shipped("warcry_cadence", Polarity.POSITIVE,
                CatalogResolver.ShippedState.CUSTOMIZED, ProviderOverride.NONE);
        CatalogResolver.Resolution kept = CatalogResolver.resolve(customized, SpellProviderMode.AUTO, true, PRESENT);
        assertEquals(CatalogResolver.Kind.LEGACY, kept.kind());
        assertEquals(CatalogResolver.Explanation.CUSTOMIZED, kept.explanation());

        CatalogResolver.Facts optIn = shipped("warcry_cadence", Polarity.POSITIVE,
                CatalogResolver.ShippedState.CUSTOMIZED, ProviderOverride.IRON_SPELLS);
        CatalogResolver.Resolution opted = CatalogResolver.resolve(optIn, SpellProviderMode.AUTO, true, PRESENT);
        assertEquals(CatalogResolver.Kind.CATALOG_SPELL, opted.kind());
        assertEquals(CatalogResolver.Explanation.CATALOG_SPELL_OPT_IN, opted.explanation());
    }

    @Test
    void explicitLegacyOverrideBeatsReplacement() {
        CatalogResolver.Resolution r = CatalogResolver.resolve(shipped("moonlit_passage", Polarity.POSITIVE,
                CatalogResolver.ShippedState.UNTOUCHED, ProviderOverride.LEGACY), SpellProviderMode.IRON_SPELLS, true, PRESENT);
        assertEquals(CatalogResolver.Kind.LEGACY, r.kind());
        assertEquals(CatalogResolver.Explanation.OVERRIDE_LEGACY, r.explanation());
    }

    @Test
    void replaceBuiltInDefaultsFalseKeepsLegacyUnlessOptedIn() {
        assertEquals(CatalogResolver.Kind.LEGACY, CatalogResolver.resolve(untouched("ghost_flame", Polarity.POSITIVE),
                SpellProviderMode.AUTO, false, PRESENT).kind());
        assertEquals(CatalogResolver.Kind.CATALOG_SPELL, CatalogResolver.resolve(shipped("ghost_flame", Polarity.POSITIVE,
                CatalogResolver.ShippedState.UNTOUCHED, ProviderOverride.IRON_SPELLS), SpellProviderMode.AUTO, false, PRESENT).kind());
    }

    @Test
    void polarityMismatchOptInIsRefused() {
        // A customized shipped positive turned offensive cannot opt into its support spell.
        CatalogResolver.Resolution r = CatalogResolver.resolve(shipped("heartstring_aria", Polarity.NEGATIVE,
                CatalogResolver.ShippedState.CUSTOMIZED, ProviderOverride.IRON_SPELLS), SpellProviderMode.AUTO, true, PRESENT);
        assertEquals(CatalogResolver.Kind.LEGACY, r.kind());
        assertEquals(CatalogResolver.Explanation.POLARITY_MISMATCH, r.explanation());
    }

    @Test
    void nonCatalogPresetsStayLegacy() {
        CatalogResolver.Resolution r = CatalogResolver.resolve(shipped("soothing_hymn", Polarity.POSITIVE,
                CatalogResolver.ShippedState.NOT_SHIPPED, ProviderOverride.IRON_SPELLS), SpellProviderMode.IRON_SPELLS, true, PRESENT);
        assertEquals(CatalogResolver.Kind.LEGACY, r.kind());
    }

    @Test
    void customSpellPresetsRequireAReviewedAdapterAndMatchingContract() {
        CatalogResolver.Resolution unknown = CatalogResolver.resolve(new CatalogResolver.Facts("x", Polarity.NEGATIVE,
                CatalogResolver.ShippedState.NOT_SHIPPED, ProviderOverride.NONE, "irons_spellbooks:blood_slash", 1, "PERFORMER"),
                SpellProviderMode.AUTO, true, PRESENT);
        assertEquals(SpellAvailability.NO_ADAPTER, unknown.availability());

        CatalogResolver.Resolution absent = CatalogResolver.resolve(new CatalogResolver.Facts("x", Polarity.POSITIVE,
                CatalogResolver.ShippedState.NOT_SHIPPED, ProviderOverride.NONE, "irons_spellbooks:healing_circle", 1,
                "PERFORMER_GROUND"), SpellProviderMode.AUTO, true, ABSENT);
        assertEquals(SpellAvailability.PROVIDER_UNAVAILABLE, absent.availability(), "no invented fallback effects");

        CatalogResolver.Resolution wrongPolarity = CatalogResolver.resolve(new CatalogResolver.Facts("x", Polarity.NEGATIVE,
                CatalogResolver.ShippedState.NOT_SHIPPED, ProviderOverride.NONE, "irons_spellbooks:healing_circle", 1,
                "PERFORMER_GROUND"), SpellProviderMode.AUTO, true, PRESENT);
        assertEquals(SpellAvailability.NO_ADAPTER, wrongPolarity.availability());

        CatalogResolver.Resolution wrongPlacement = CatalogResolver.resolve(new CatalogResolver.Facts("x", Polarity.NEGATIVE,
                CatalogResolver.ShippedState.NOT_SHIPPED, ProviderOverride.NONE, "irons_spellbooks:earthquake", 1,
                "PERFORMER"), SpellProviderMode.AUTO, true, PRESENT);
        assertEquals(SpellAvailability.NO_ADAPTER, wrongPlacement.availability());

        CatalogResolver.Resolution ok = CatalogResolver.resolve(new CatalogResolver.Facts("x", Polarity.NEGATIVE,
                CatalogResolver.ShippedState.NOT_SHIPPED, ProviderOverride.NONE, "irons_spellbooks:earthquake", 1,
                "PERFORMER_GROUND"), SpellProviderMode.AUTO, true, PRESENT);
        assertTrue(ok.availability().available());
        assertEquals(CatalogResolver.Kind.CUSTOM_SPELL, ok.kind());
    }
}

package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.aura.InstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.ShippedAuraDefaults;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Catalog completeness against the production tables: every one of the 42 shipped
 * instruments has a positive and an offensive replacement (84 auras), the catalog
 * agrees with the canonical mapping tables and the shipped default presets, and
 * only the eight reviewed spells are used.
 */
class DefaultSpellCatalogTest {

    @Test
    void fortyTwoInstrumentsEightyFourAuras() {
        assertEquals(42, DefaultSpellCatalog.pairs().size());
        assertEquals(31, DefaultSpellCatalog.pairs().stream().filter(p -> !p.mobile()).count());
        assertEquals(11, DefaultSpellCatalog.pairs().stream().filter(DefaultSpellCatalog.InstrumentPair::mobile).count());
        assertEquals(84, DefaultSpellCatalog.auraToSpell().size());
        Set<String> instruments = DefaultSpellCatalog.pairs().stream()
                .map(DefaultSpellCatalog.InstrumentPair::instrumentId).collect(Collectors.toSet());
        assertEquals(42, instruments.size(), "instrument ids are unique");
    }

    @Test
    void catalogCoversExactlyTheShippedPresets() {
        Set<String> shipped = ShippedAuraDefaults.all().stream()
                .map(ShippedAuraDefaults.ShippedPreset::id).collect(Collectors.toSet());
        assertEquals(84, shipped.size());
        assertEquals(shipped, DefaultSpellCatalog.auraToSpell().keySet(),
                "every shipped instrument aura has a catalog spell and nothing else does");
    }

    @Test
    void polarityAndTierAgreeWithShippedDefaults() {
        for (DefaultSpellCatalog.InstrumentPair pair : DefaultSpellCatalog.pairs()) {
            ShippedAuraDefaults.ShippedPreset pos = ShippedAuraDefaults.byId(pair.positiveAuraId()).orElseThrow();
            ShippedAuraDefaults.ShippedPreset off = ShippedAuraDefaults.byId(pair.offensiveAuraId()).orElseThrow();
            assertFalse(pos.offensive(), pair.positiveAuraId());
            assertTrue(off.offensive(), pair.offensiveAuraId());
            assertTrue(pair.positiveSpell().support(), pair.positiveAuraId() + " must map to a support spell");
            assertFalse(pair.offensiveSpell().support(), pair.offensiveAuraId() + " must map to an offensive spell");
            ShippedAuraDefaults.Tier tier = pair.mobile() ? ShippedAuraDefaults.Tier.MOBILE : ShippedAuraDefaults.Tier.STATIONARY;
            assertEquals(tier, pos.tier(), pair.positiveAuraId());
            assertEquals(tier, off.tier(), pair.offensiveAuraId());
        }
    }

    @Test
    void onlyTheEightReviewedSpellsAreUsed() {
        Set<DefaultSpellCatalog.CatalogSpell> used = EnumSet.noneOf(DefaultSpellCatalog.CatalogSpell.class);
        used.addAll(DefaultSpellCatalog.auraToSpell().values());
        assertEquals(EnumSet.allOf(DefaultSpellCatalog.CatalogSpell.class), used, "all eight are used");
        Set<String> ids = new HashSet<>();
        for (DefaultSpellCatalog.CatalogSpell s : DefaultSpellCatalog.CatalogSpell.values()) ids.add(s.spellId());
        assertEquals(Set.of("irons_spellbooks:healing_circle", "irons_spellbooks:fortify", "irons_spellbooks:cleanse",
                "irons_spellbooks:frostwave", "irons_spellbooks:heat_surge", "irons_spellbooks:shockwave",
                "irons_spellbooks:earthquake", "irons_spellbooks:poison_splash"), ids);
        // Field spells are the placed ones; instant spells are performer-centered.
        for (DefaultSpellCatalog.CatalogSpell s : DefaultSpellCatalog.CatalogSpell.values()) {
            assertEquals(s.kind() == DefaultSpellCatalog.FieldKind.PERSISTENT_FIELD, s.groundPlaced(), s.name());
        }
    }

    @Test
    void stationaryPairsMatchCanonicalMappingTables() {
        // 1.7.0: the canonical pairs live in ShippedMappings (which also generates the
        // shipped instrument_map datapack file).
        assertEquals(31, com.crims.effectiveinstruments.aura.ShippedMappings.stationary().size());
        for (DefaultSpellCatalog.InstrumentPair pair : DefaultSpellCatalog.pairs()) {
            if (pair.mobile()) continue;
            var shipped = com.crims.effectiveinstruments.aura.ShippedMappings.stationary().get(pair.instrumentId());
            assertEquals(shipped.positive(), pair.positiveAuraId(), pair.instrumentId());
            assertEquals(shipped.offensive(), pair.offensiveAuraId(), pair.instrumentId());
        }
    }

    @Test
    void mobilePairsMatchCanonicalMappingTable() {
        assertEquals(11, com.crims.effectiveinstruments.aura.ShippedMappings.mobile().size());
        for (DefaultSpellCatalog.InstrumentPair pair : DefaultSpellCatalog.pairs()) {
            if (!pair.mobile()) continue;
            var shipped = com.crims.effectiveinstruments.aura.ShippedMappings.mobile().get(pair.instrumentId());
            assertEquals(shipped.positive(), pair.positiveAuraId(), pair.instrumentId());
            assertEquals(shipped.offensive(), pair.offensiveAuraId(), pair.instrumentId());
            assertTrue(pair.instrumentId().startsWith("immersive_melodies:"), pair.instrumentId());
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> staticMap(Class<?> owner, String field) throws Exception {
        Field f = owner.getDeclaredField(field);
        f.setAccessible(true);
        return (Map<String, String>) f.get(null);
    }
}

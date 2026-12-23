package com.crims.effectiveinstruments.aura;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Handoff §6 "Selector consistency": Default / Off / explicit and the fallbacks. */
class SelectionRulesTest {

    private static final Map<String, SelectionRules.PresetView> P = new LinkedHashMap<>();

    static {
        P.put("pos", new SelectionRules.PresetView("pos", true, true, false, true));
        P.put("off", new SelectionRules.PresetView("off", true, true, false, true));
        P.put("hidden", new SelectionRules.PresetView("hidden", true, true, false, false));
        P.put("disabled", new SelectionRules.PresetView("disabled", false, true, false, true));
        P.put("mob", new SelectionRules.PresetView("mob", true, false, true, false));
        P.put("mob_off", new SelectionRules.PresetView("mob_off", true, false, true, false));
    }

    private static final SelectionRules.MappingView LYRE = new SelectionRules.MappingView("pos", List.of("pos", "off", "hidden", "disabled"));
    private static final SelectionRules.MappingView FLUTE = new SelectionRules.MappingView("mob", List.of("mob", "mob_off"));

    private static SelectionRules.Outcome resolve(BuffTier t, SelectionMode m, String id, SelectionRules.MappingView map) {
        return SelectionRules.resolve(t, m, id, map, P, P.values());
    }

    @Test
    void stationaryOffersUsableSelectorVisibleChoicesOnly() {
        assertEquals(List.of("pos", "off"), SelectionRules.allowedIds(BuffTier.STATIONARY, LYRE, P, P.values()));
    }

    @Test
    void mobileOffensivePresetsHiddenFromTheStationarySelectorStayChoosable() {
        assertEquals(List.of("mob", "mob_off"), SelectionRules.allowedIds(BuffTier.MOBILE, FLUTE, P, P.values()));
    }

    @Test
    void unmappedInstrumentsOfferOnlyVisibleChoicesOfTheTier() {
        assertEquals(List.of("pos", "off"), SelectionRules.allowedIds(BuffTier.STATIONARY, null, P, P.values()));
        assertEquals(List.of(), SelectionRules.allowedIds(BuffTier.MOBILE, null, P, P.values()),
                "mobile presets ship hidden: an unmapped IM instrument offers nothing the server would reject");
    }

    @Test
    void theThreeModesMeanDifferentThings() {
        assertEquals("pos", resolve(BuffTier.STATIONARY, SelectionMode.DEFAULT, null, LYRE).auraId());
        assertNull(resolve(BuffTier.STATIONARY, SelectionMode.OFF, null, LYRE).auraId());
        assertEquals(SelectionRules.Reason.OFF, resolve(BuffTier.STATIONARY, SelectionMode.OFF, null, LYRE).reason());
        assertEquals("off", resolve(BuffTier.STATIONARY, SelectionMode.EXPLICIT, "off", LYRE).auraId());
    }

    @Test
    void firstOffensiveFluteChoiceIsHonoured() {
        SelectionRules.Outcome o = resolve(BuffTier.MOBILE, SelectionMode.EXPLICIT, "mob_off", FLUTE);
        assertEquals("mob_off", o.auraId());
        assertEquals(SelectionRules.Reason.EXPLICIT, o.reason());
    }

    @Test
    void removedDisabledOrWrongTierSavedChoicesFallBackToTheDefault() {
        for (String bad : new String[]{"gone", "disabled", "mob", "hidden"}) {
            SelectionRules.Outcome o = resolve(BuffTier.STATIONARY, SelectionMode.EXPLICIT, bad, LYRE);
            assertEquals("pos", o.auraId(), bad);
            assertEquals(SelectionRules.Reason.SAVED_CHOICE_UNAVAILABLE, o.reason(), bad);
        }
    }

    @Test
    void unmappedWithoutAChoiceRunsNothingAndSaysWhy() {
        SelectionRules.Outcome o = resolve(BuffTier.STATIONARY, SelectionMode.DEFAULT, null, null);
        assertNull(o.auraId());
        assertEquals(SelectionRules.Reason.NO_MAPPING, o.reason());
        assertEquals("pos", resolve(BuffTier.STATIONARY, SelectionMode.EXPLICIT, "pos", null).auraId());
    }

    @Test
    void unusableDefaultIsReported() {
        SelectionRules.MappingView broken = new SelectionRules.MappingView("disabled", List.of("disabled"));
        assertEquals(SelectionRules.Reason.DEFAULT_UNAVAILABLE, resolve(BuffTier.STATIONARY, SelectionMode.DEFAULT, null, broken).reason());
    }
}

package com.crims.effectiveinstruments.compat;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression checks for {@link TemporaryPropFilter} (SE-004 / XM-003).
 */
class TemporaryPropFilterTest {

    @Test
    void nullAndEmptyTagsAreNotTemporaryProps() {
        assertFalse(TemporaryPropFilter.isTemporaryProp(null));
        assertFalse(TemporaryPropFilter.isTemporaryTag(null));
        assertFalse(TemporaryPropFilter.isTemporaryTag(new CompoundTag()));
    }

    @Test
    void recognizesTownsteadSuiteAndMcaTemporaryTags() {
        CompoundTag townstead = new CompoundTag();
        townstead.putBoolean(TemporaryPropFilter.TOWNSTEAD_PROP_KEY, true);
        assertTrue(TemporaryPropFilter.isTemporaryTag(townstead));

        CompoundTag suite = new CompoundTag();
        suite.putBoolean(TemporaryPropFilter.SUITE_TEMPORARY_PROP_KEY, true);
        assertTrue(TemporaryPropFilter.isTemporaryTag(suite));

        CompoundTag mcaTemp = new CompoundTag();
        mcaTemp.putBoolean(TemporaryPropFilter.MCA_TEMPORARY_KEY, true);
        assertTrue(TemporaryPropFilter.isTemporaryTag(mcaTemp));

        CompoundTag nonNumericMarker = new CompoundTag();
        nonNumericMarker.putString(TemporaryPropFilter.TOWNSTEAD_PROP_KEY, "display");
        assertTrue(TemporaryPropFilter.isTemporaryTag(nonNumericMarker));
    }

    @Test
    void recognizesMcaTemporaryComponentValues() {
        assertTrue(TemporaryPropFilter.isTemporaryComponentValue(Boolean.TRUE));
        assertFalse(TemporaryPropFilter.isTemporaryComponentValue(Boolean.FALSE));
        assertFalse(TemporaryPropFilter.isTemporaryComponentValue(null));
    }

    @Test
    void falseFlagAndUnrelatedTagsAreNotTemporaryProps() {
        CompoundTag falseFlags = new CompoundTag();
        falseFlags.putBoolean(TemporaryPropFilter.TOWNSTEAD_PROP_KEY, false);
        falseFlags.putBoolean(TemporaryPropFilter.SUITE_TEMPORARY_PROP_KEY, false);
        falseFlags.putBoolean(TemporaryPropFilter.MCA_TEMPORARY_KEY, false);
        falseFlags.putString("melody", "immersive_melodies:song.mid");
        assertFalse(TemporaryPropFilter.isTemporaryTag(falseFlags));
    }
}

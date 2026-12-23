package com.crims.effectiveinstruments.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises the production {@link AnvilRepairMath} used by {@link InstrumentAnvilHandler}. */
class InstrumentAnvilHandlerMathTest {

    @Test
    void escalationMatchesVanillaAndSaturates() {
        assertEquals(1, AnvilRepairMath.increasedRepairCost(0));
        assertEquals(3, AnvilRepairMath.increasedRepairCost(1));
        assertEquals(63, AnvilRepairMath.increasedRepairCost(31));
        assertEquals(Integer.MAX_VALUE, AnvilRepairMath.increasedRepairCost(Integer.MAX_VALUE));
    }

    @Test
    void combineSumsPlusBonusAndClamps() {
        AnvilRepairMath.Repair r = AnvilRepairMath.combine(1000, 440, 440, 12, 0, 0);
        assertEquals(1000, r.newDurability());
        assertEquals(1, r.materialsUsed());
        assertEquals(1, r.nextRepairCost());
        assertEquals(3, r.levelCost());
        assertEquals(400, AnvilRepairMath.combine(1000, 100, 300, 0, 0, 0).newDurability());
    }

    @Test
    void combineUsesTheLargerPriorWorkOfEitherInput() {
        assertEquals(AnvilRepairMath.increasedRepairCost(15), AnvilRepairMath.combine(1000, 100, 100, 12, 1, 15).nextRepairCost());
        assertEquals(AnvilRepairMath.increasedRepairCost(15), AnvilRepairMath.combine(1000, 100, 100, 12, 15, 1).nextRepairCost());
    }

    @Test
    void noGainMeansNoRecipe() {
        assertNull(AnvilRepairMath.combine(1000, 1000, 500, 12, 0, 0), "full left input");
        assertNull(AnvilRepairMath.combine(1000, 500, 0, 0, 0, 0), "broken right input, no bonus");
        assertNull(AnvilRepairMath.material(1000, 1000, 200, 64, 0), "full input");
        assertNull(AnvilRepairMath.material(1000, 100, 200, 0, 0), "no material");
    }

    @Test
    void brokenInputRepairs() {
        assertEquals(240, AnvilRepairMath.material(1200, 0, 240, 1, 0).newDurability());
        assertEquals(144, AnvilRepairMath.combine(1200, 0, 0, 12, 0, 0).newDurability());
    }

    @Test
    void materialRoundsUpAndIsBoundedByTheStack() {
        AnvilRepairMath.Repair r = AnvilRepairMath.material(1000, 900, 240, 64, 0);
        assertEquals(1, r.materialsUsed());
        assertEquals(1000, r.newDurability());
        AnvilRepairMath.Repair two = AnvilRepairMath.material(1000, 500, 240, 64, 0);
        assertEquals(3, two.materialsUsed());
        assertEquals(1000, two.newDurability());
        AnvilRepairMath.Repair capped = AnvilRepairMath.material(1000, 0, 100, 3, 0);
        assertEquals(3, capped.materialsUsed());
        assertEquals(300, capped.newDurability());
        assertEquals(1 + 3 * 2, capped.levelCost());
    }

    @Test
    void hugeConfiguredValuesNeverOverflow() {
        AnvilRepairMath.Repair r = AnvilRepairMath.combine(Integer.MAX_VALUE, Integer.MAX_VALUE - 10,
                Integer.MAX_VALUE, 100, Integer.MAX_VALUE, 0);
        assertEquals(Integer.MAX_VALUE, r.newDurability());
        assertTrue(r.levelCost() > 0);
        AnvilRepairMath.Repair m = AnvilRepairMath.material(Integer.MAX_VALUE, 0, Integer.MAX_VALUE, 64, 0);
        assertEquals(Integer.MAX_VALUE, m.newDurability());
        assertEquals(1, m.materialsUsed());
    }
}

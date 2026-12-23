package com.crims.effectiveinstruments.aura;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Handoff §8D: duets form only within range; a chain of performers is one ensemble. */
class DuetDirectorTest {

    private static DuetDirector.Member m(int n, double x) {
        return new DuetDirector.Member(new UUID(0, n), new Vec3(x, 64, 0), 0xFFFFFF);
    }

    @Test
    void groupsWithinRangeAndIgnoresLoners() {
        List<List<DuetDirector.Member>> g = DuetDirector.groups(List.of(m(1, 0), m(2, 5), m(3, 30)), 8);
        assertEquals(1, g.size());
        assertEquals(2, g.get(0).size());
    }

    @Test
    void chainsFormOneEnsemble() {
        assertEquals(1, DuetDirector.groups(List.of(m(1, 0), m(2, 7), m(3, 14)), 8).size());
        assertEquals(3, DuetDirector.groups(List.of(m(1, 0), m(2, 7), m(3, 14)), 8).get(0).size());
    }

    @Test
    void separationEndsTheDuet() {
        assertEquals(0, DuetDirector.groups(List.of(m(1, 0), m(2, 9)), 8).size());
    }
}

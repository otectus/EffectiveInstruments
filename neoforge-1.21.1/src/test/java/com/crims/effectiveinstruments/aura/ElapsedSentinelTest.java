package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.util.GameClock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Handoff §2.1: "never" must be explicit and tested before subtraction. These tests
 * exercise the production {@link GameClock} used by every throttle, linger, prune,
 * discovery and cooldown check in 1.7.0, at tick 0, at a later world time, and after
 * the clock moved backwards (a second world in the same JVM).
 */
class ElapsedSentinelTest {

    /** The 1.6.0 idiom, kept to document the bug it caused. */
    private static boolean legacyElapsed(long now, long last, long window) {
        return now - last >= window;
    }

    @Test
    void legacyMinValueSentinelNeverElapsed() {
        // At tick 100 the subtraction is -9223372036854775708: the first mobile
        // selection was thrown away and the discovery scan never ran.
        assertEquals(-9223372036854775708L, 100L - Long.MIN_VALUE);
        assertFalse(legacyElapsed(100L, Long.MIN_VALUE, 5));
    }

    @Test
    void neverHasAlwaysElapsed() {
        for (long now : new long[]{0L, 1L, 100L, 1_200L, 10_000_000L, Long.MAX_VALUE}) {
            assertTrue(GameClock.elapsed(now, GameClock.NEVER, 5), "now=" + now);
            assertTrue(GameClock.elapsed(now, GameClock.NEVER, 1_200), "now=" + now);
            assertFalse(GameClock.within(now, GameClock.NEVER, 5));
        }
    }

    @Test
    void firstChoiceIsAcceptedAndARapidSecondOneIsThrottled() {
        long first = 100L;
        assertFalse(GameClock.within(first, GameClock.NEVER, 5), "first selection accepted");
        assertTrue(GameClock.within(first + 2, first, 5), "second within 5 ticks throttled");
        assertFalse(GameClock.within(first + 5, first, 5), "accepted again after 5 ticks");
    }

    @Test
    void tickZeroWorks() {
        assertTrue(GameClock.elapsed(0L, GameClock.NEVER, 1_200));
        assertFalse(GameClock.elapsed(0L, 0L, 1_200));
        assertTrue(GameClock.elapsed(1_200L, 0L, 1_200), "prune runs again after 1200 ticks");
    }

    @Test
    void backwardsClockCountsAsElapsed() {
        // A previous world left last=50_000; the new world starts at 10.
        assertTrue(GameClock.elapsed(10L, 50_000L, 5));
        assertTrue(GameClock.elapsed(10L, 50_000L, 1_200));
        assertEquals(Long.MAX_VALUE, GameClock.since(10L, 50_000L));
        assertEquals(Long.MAX_VALUE, GameClock.since(10L, GameClock.NEVER));
        assertEquals(7L, GameClock.since(17L, 10L));
    }
}

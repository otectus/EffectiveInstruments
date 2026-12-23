package com.crims.effectiveinstruments.aura;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the production {@link ActivationWindow} (replaces the 1.4.9 test that
 * re-implemented the window locally). Defaults: noteWindow 100, thresholdWindow 40.
 */
class ActivationWindowTest {

    @Test
    void noNotesIsInactive() {
        assertFalse(new ActivationWindow().isActive(0, 100, 40, 1));
    }

    @Test
    void firstQualifyingNoteActivatesOnItsTick() {
        ActivationWindow w = new ActivationWindow();
        w.record(100, 40);
        assertTrue(w.isActive(100, 100, 40, 1), "first note applies that tick");
    }

    @Test
    void twoNoteThresholdTakesTwoNotes() {
        ActivationWindow w = new ActivationWindow();
        w.record(10, 40);
        assertFalse(w.isActive(10, 100, 40, 2));
        w.record(15, 40);
        assertTrue(w.isActive(15, 100, 40, 2));
    }

    @Test
    void noteWindowExpires() {
        ActivationWindow w = new ActivationWindow();
        w.record(0, 40);
        assertTrue(w.isActive(100, 100, 200, 1), "still active at exactly noteWindow");
        assertFalse(w.isActive(101, 100, 200, 1), "inactive one tick later");
    }

    @Test
    void thresholdWindowSlides() {
        ActivationWindow w = new ActivationWindow();
        w.record(0, 40);
        w.record(10, 40);
        assertEquals(2, w.notesInWindow(40, 40));
        assertEquals(1, w.notesInWindow(45, 40));
        assertFalse(w.isActive(45, 100, 40, 2));
    }

    @Test
    void resetForgetsEverything() {
        ActivationWindow w = new ActivationWindow();
        w.record(5, 40);
        w.reset();
        assertFalse(w.isActive(5, 100, 40, 1));
    }

    @Test
    void backwardsClockStartsOver() {
        ActivationWindow w = new ActivationWindow();
        w.record(50_000, 40);
        w.record(10, 40); // new world
        assertEquals(1, w.notesInWindow(10, 40));
        assertTrue(w.isActive(10, 100, 40, 1));
    }

    @Test
    void floodIsBounded() {
        ActivationWindow w = new ActivationWindow();
        for (int i = 0; i < 10_000; i++) w.record(100, 600);
        assertTrue(w.notesInWindow(100, 600) <= ActivationWindow.MAX_TRACKED);
    }
}

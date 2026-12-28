package com.crims.effectiveinstruments.melody;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Acceptance tests for {@link OrderPatternMatcher} (§4.3, §7 matrix: Order state machine).
 */
class OrderPatternMatcherTest {

    @Test
    void matchesOrderedSequenceAcrossLongNonRhythmicPausesAndExpiresOnlyAfterInactivityLimit() {
        OrderPatternMatcher m = new OrderPatternMatcher();
        m.configure(7L, ActivationPolicy.SELECTED_PATTERN, NoteDomain.GRID_3X7, "zephyrs_blessing",
                Map.of("zephyrs_blessing", List.of("M1", "M3", "M5", "H1")), 200);

        // Irregular timing (1 tick, 80 ticks, 199 ticks) is never penalized.
        assertEquals(1, m.step(7L, "m1", false, 10L).matchedCount());
        assertEquals(2, m.step(7L, "E4", false, 90L).matchedCount(), "diatonic alias E4 normalizes to M3");
        assertEquals(3, m.step(7L, "M5", false, 289L).matchedCount());
        OrderPatternMatcher.StepOutcome done = m.step(7L, "C5", false, 488L);
        assertTrue(done.isMatch());
        assertEquals("zephyrs_blessing", done.matchedAuraId());
        assertEquals(0, m.matchedCount(488L), "buffer resets cleanly after match");

        // Partial progress past inactivityResetTicks (200) expires before evaluating the new note.
        assertEquals(1, m.step(7L, "M1", false, 500L).matchedCount());
        assertEquals(2, m.step(7L, "M3", false, 520L).matchedCount());
        OrderPatternMatcher.StepOutcome afterSilence = m.step(7L, "M5", false, 725L); // 205 ticks > 200
        assertEquals(OrderPatternMatcher.Status.RESET_MISMATCH, afterSilence.status());
        assertEquals(0, afterSilence.matchedCount());
    }

    @Test
    void heldNoteReleaseNeverAdvancesOrResetsPartialSequence() {
        OrderPatternMatcher m = new OrderPatternMatcher();
        m.configure(1L, ActivationPolicy.SELECTED_PATTERN, NoteDomain.GRID_2X7, "moonlit_passage",
                Map.of("moonlit_passage", List.of("L1", "H3", "L5")), 200);

        assertEquals(1, m.step(1L, "L1", false, 100L).matchedCount());
        // Releasing L1 or even an unrelated held key must be a complete no-op.
        OrderPatternMatcher.StepOutcome rel1 = m.step(1L, "L1", true, 115L);
        OrderPatternMatcher.StepOutcome rel2 = m.step(1L, "H7", true, 116L);
        assertEquals(OrderPatternMatcher.Status.IGNORED_RELEASE, rel1.status());
        assertEquals(OrderPatternMatcher.Status.IGNORED_RELEASE, rel2.status());
        assertEquals(1, m.matchedCount(116L));

        assertEquals(2, m.step(1L, "H3", false, 120L).matchedCount());
        assertTrue(m.step(1L, "L5", false, 130L).isMatch());
    }

    @Test
    void repeatedNotesCountAcrossTicksWhileSameTickDuplicatesDedupAndChordsReset() {
        OrderPatternMatcher m = new OrderPatternMatcher();
        m.configure(3L, ActivationPolicy.PATTERN_SELECTS_AURA, NoteDomain.MIDI_CHROMATIC, null,
                Map.of("windstep_mobile", List.of("C4", "C4", "G4")), 200);

        assertEquals(1, m.step(3L, "C4", false, 50L).matchedCount());
        // Same-tick duplicate bounce of C4 must not advance to 2/3.
        OrderPatternMatcher.StepOutcome dup = m.step(3L, "C4", false, 50L);
        assertEquals(OrderPatternMatcher.Status.IGNORED_DUPLICATE, dup.status());
        assertEquals(1, m.matchedCount(50L));

        // Genuine second tap on the next tick advances to 2/3.
        assertEquals(2, m.step(3L, "C4", false, 51L).matchedCount());

        // Playing two distinct notes (G4 + E4) on the exact same tick is an unordered chord -> reset!
        // First, test chord poisoning mid-progress before match:
        m.resetProgress();
        assertEquals(1, m.step(3L, "C4", false, 60L).matchedCount());
        OrderPatternMatcher.StepOutcome chord = m.step(3L, "E4", false, 60L);
        assertEquals(OrderPatternMatcher.Status.RESET_CHORD, chord.status());
        assertEquals(0, m.matchedCount(60L));
        // Further notes on that poisoned tick 60 stay rejected.
        assertEquals(OrderPatternMatcher.Status.RESET_CHORD, m.step(3L, "C4", false, 60L).status());

        // Clean sequence on ticks 70, 71, 72 matches.
        assertEquals(1, m.step(3L, "C4", false, 70L).matchedCount());
        assertEquals(2, m.step(3L, "C4", false, 71L).matchedCount());
        assertTrue(m.step(3L, "G4", false, 72L).isMatch());
    }

    @Test
    void selectedPatternKeepsKmpPrefixWhileMultiPatternNeverFiresUnintendedAuraOnFailedPrefix() {
        // 1. Single-target SELECTED_PATTERN retains KMP proper prefix on mismatch.
        OrderPatternMatcher single = new OrderPatternMatcher();
        single.configure(1L, ActivationPolicy.SELECTED_PATTERN, NoteDomain.GRID_3X7, "zephyrs_blessing",
                Map.of("zephyrs_blessing", List.of("M1", "M2", "M1", "M3")), 200);
        single.step(1L, "M1", false, 10L);
        single.step(1L, "M2", false, 12L);
        single.step(1L, "M1", false, 14L);
        // Mistyping M2 instead of M3 leaves "M1 M2 M1 M2", whose longest prefix of target is "M1 M2" (2/4).
        OrderPatternMatcher.StepOutcome kmp = single.step(1L, "M2", false, 16L);
        assertEquals(OrderPatternMatcher.Status.PROGRESS, kmp.status());
        assertEquals(2, kmp.matchedCount());
        single.step(1L, "M1", false, 18L);
        assertTrue(single.step(1L, "M3", false, 20L).isMatch());

        // 2. Multi-target PATTERN_SELECTS_AURA: failed prefix [M1, M2] + mistyped M3 must NEVER
        // complete offensive aura_b = [M2, M3]!
        OrderPatternMatcher multi = new OrderPatternMatcher();
        multi.configure(2L, ActivationPolicy.PATTERN_SELECTS_AURA, NoteDomain.GRID_3X7, null,
                Map.of(
                        "support_aura", List.of("M1", "M2", "M5"),
                        "offensive_aura", List.of("M2", "M3")
                ), 200);
        assertEquals(1, multi.step(2L, "M1", false, 10L).matchedCount());
        assertEquals(2, multi.step(2L, "M2", false, 12L).matchedCount());
        OrderPatternMatcher.StepOutcome mistyped = multi.step(2L, "M3", false, 14L);
        assertFalse(mistyped.isMatch(), "failed attempt at support_aura must NEVER fire offensive_aura");
        assertEquals(OrderPatternMatcher.Status.RESET_MISMATCH, mistyped.status());
        assertEquals(0, multi.matchedCount(14L));

        // Restarting support_aura from M1 mid-attempt recovers to length 1 cleanly and completes support_aura.
        assertEquals(1, multi.step(2L, "M1", false, 20L).matchedCount());
        assertEquals(2, multi.step(2L, "M2", false, 22L).matchedCount());
        assertEquals(1, multi.step(2L, "M1", false, 24L).matchedCount());
        assertEquals(2, multi.step(2L, "M2", false, 26L).matchedCount());
        OrderPatternMatcher.StepOutcome matchedSupport = multi.step(2L, "M5", false, 28L);
        assertTrue(matchedSupport.isMatch());
        assertEquals("support_aura", matchedSupport.matchedAuraId());
    }

    @Test
    void rejectsStaleSessionGenerationInvalidDomainTokensAndResetsOnTargetAuraSwitch() {
        OrderPatternMatcher m = new OrderPatternMatcher();
        m.configure(10L, ActivationPolicy.SELECTED_PATTERN, NoteDomain.DRUM_GLORIOUS, "warcry_cadence",
                Map.of(
                        "warcry_cadence", List.of("DON", "KA", "DON"),
                        "battle_fanfare", List.of("KA", "DON", "KA")
                ), 200);

        assertEquals(1, m.step(10L, "DON", false, 5L).matchedCount());
        assertEquals(OrderPatternMatcher.Status.REJECTED_STALE_SESSION,
                m.step(9L, "KA", false, 6L).status(), "delayed old-session note rejected");
        assertEquals(OrderPatternMatcher.Status.REJECTED_INVALID_NOTE,
                m.step(10L, "H7", false, 7L).status(), "grid note rejected on 2-voice drum");
        assertEquals(1, m.matchedCount(7L));

        // Switching selected aura clears partial progress toward previous aura.
        m.updateSelectedAura("battle_fanfare", 200);
        assertEquals(0, m.matchedCount(8L));
        assertEquals(1, m.step(10L, "KA", false, 9L).matchedCount());
        assertEquals(2, m.step(10L, "DON", false, 10L).matchedCount());
        OrderPatternMatcher.StepOutcome win = m.step(10L, "KA", false, 11L);
        assertTrue(win.isMatch());
        assertEquals("battle_fanfare", win.matchedAuraId());
    }
}

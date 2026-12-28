package com.crims.effectiveinstruments.melody;

import com.crims.effectiveinstruments.aura.ActivationWindow;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Throughput and bounded-state benchmark comparing 1.7.x {@link ActivationWindow}
 * against 1.8.0 {@link OrderPatternMatcher} across 64 concurrent performers with
 * rapid accepted notes, rejected tokens, releases, and multi-aura catalogs.
 */
class PatternMatcherBenchmarkTest {

    @Test
    void multiPerformerThroughputAndBoundedSessionFootprint() {
        final int performers = 64;
        final int notesPerPerformer = 250;
        final int totalNotes = performers * notesPerPerformer;

        InstrumentPatternConfig cfg = new InstrumentPatternConfig(
                ActivationPolicy.PATTERN_SELECTS_AURA, null, null, null, null,
                Map.of(), new InstrumentPatternConfig.GeneratorRule(true, 5, 6, null));
        PatternGenerator.GenerationResult gen = PatternGenerator.resolve(
                0x9E3779B97F4A7C15L,
                "stationary",
                "genshinstrument:windsong_lyre",
                NoteDomain.GRID_3X7,
                List.of("aura_1", "aura_2", "aura_3", "aura_4", "aura_5", "aura_6", "aura_7", "aura_8"),
                cfg,
                ActivationPolicy.PATTERN_SELECTS_AURA,
                5);
        assertInstanceOf(PatternGenerator.GenerationResult.Ok.class, gen);
        Map<String, List<String>> catalog = new LinkedHashMap<>(((PatternGenerator.GenerationResult.Ok) gen).patterns());

        List<ActivationWindow> legacyWindows = new ArrayList<>(performers);
        List<OrderPatternMatcher> selectedMatchers = new ArrayList<>(performers);
        List<OrderPatternMatcher> multiMatchers = new ArrayList<>(performers);
        for (int i = 0; i < performers; i++) {
            legacyWindows.add(new ActivationWindow());
            OrderPatternMatcher sel = new OrderPatternMatcher();
            sel.configure(1L, ActivationPolicy.SELECTED_PATTERN, NoteDomain.GRID_3X7,
                    "aura_1", Map.of("aura_1", catalog.get("aura_1")), 300);
            selectedMatchers.add(sel);

            OrderPatternMatcher multi = new OrderPatternMatcher();
            multi.configure(1L, ActivationPolicy.PATTERN_SELECTS_AURA, NoteDomain.GRID_3X7,
                    null, catalog, 300);
            multiMatchers.add(multi);
        }

        List<String> tokens = NoteDomain.GRID_3X7.canonicalTokens();
        // Warmup JIT
        for (int n = 0; n < 2000; n++) {
            int p = n & (performers - 1);
            String tok = tokens.get(n % tokens.size());
            legacyWindows.get(p).record(n, 40);
            selectedMatchers.get(p).step(1L, tok, false, n);
            multiMatchers.get(p).step(1L, tok, false, n);
        }
        for (int p = 0; p < performers; p++) {
            legacyWindows.get(p).reset();
            selectedMatchers.get(p).resetProgress();
            multiMatchers.get(p).resetProgress();
        }

        long t0 = System.nanoTime();
        int legacyActive = 0;
        for (int step = 0; step < notesPerPerformer; step++) {
            long tick = 100L + step;
            for (int p = 0; p < performers; p++) {
                ActivationWindow w = legacyWindows.get(p);
                w.record(tick, 40);
                if (w.isActive(tick, 100, 40, 3)) legacyActive++;
            }
        }
        long legacyNs = System.nanoTime() - t0;

        long t1 = System.nanoTime();
        int selectedMatches = 0;
        List<String> targetSeq = catalog.get("aura_1");
        for (int step = 0; step < notesPerPerformer; step++) {
            long tick = 100L + step;
            String tok = (step % 7 == 6) ? "INVALID_NOISE" : targetSeq.get(step % targetSeq.size());
            boolean release = (step % 11 == 10);
            for (int p = 0; p < performers; p++) {
                OrderPatternMatcher.StepOutcome out = selectedMatchers.get(p).step(1L, tok, release, tick);
                if (out.isMatch()) selectedMatches++;
            }
        }
        long selectedNs = System.nanoTime() - t1;

        long t2 = System.nanoTime();
        int multiMatches = 0;
        List<List<String>> seqs = new ArrayList<>(catalog.values());
        for (int step = 0; step < notesPerPerformer; step++) {
            long tick = 100L + step;
            for (int p = 0; p < performers; p++) {
                List<String> seq = seqs.get((p + step / 6) % seqs.size());
                String tok = seq.get(step % seq.size());
                long genToken = (step % 29 == 28) ? 999L : 1L;
                OrderPatternMatcher.StepOutcome out = multiMatchers.get(p).step(genToken, tok, false, tick);
                if (out.isMatch()) multiMatches++;
            }
        }
        long multiNs = System.nanoTime() - t2;

        double legacyPerNoteNs = (double) legacyNs / totalNotes;
        double selectedPerNoteNs = (double) selectedNs / totalNotes;
        double multiPerNoteNs = (double) multiNs / totalNotes;
        System.out.printf(
                "[EI Benchmark] notes=%d performers=%d | legacy=%.1f ns/note | selectedPattern=%.1f ns/note | multiPattern(8)=%.1f ns/note%n",
                totalNotes, performers, legacyPerNoteNs, selectedPerNoteNs, multiPerNoteNs);

        assertTrue(legacyActive > 0);
        assertTrue(selectedMatches > 0);
        assertTrue(multiMatches > 0);
        assertTrue(selectedPerNoteNs < 5_000.0, "SELECTED_PATTERN too slow: " + selectedPerNoteNs + " ns/note");
        assertTrue(multiPerNoteNs < 5_000.0, "PATTERN_SELECTS_AURA too slow: " + multiPerNoteNs + " ns/note");

        for (OrderPatternMatcher m : multiMatchers) {
            m.configure(2L, ActivationPolicy.LEGACY_ACTIVITY, NoteDomain.GRID_3X7, null, Map.of(), 300);
            assertEquals(0, m.matchedCount(1000L));
            assertEquals(0, m.expectedLength(1000L));
            assertNull(m.expectedAuraId(1000L));
        }
    }
}

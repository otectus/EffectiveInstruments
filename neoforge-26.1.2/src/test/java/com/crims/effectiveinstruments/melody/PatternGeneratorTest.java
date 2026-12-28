package com.crims.effectiveinstruments.melody;

import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.ShippedMappings;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Acceptance tests for {@link PatternGenerator} and {@link NoteDomain} (§4.2, §7 matrix).
 */
class PatternGeneratorTest {

    @Test
    void generatedPatternsAreDeterministicOrderIndependentAndRerollOnSeedChange() {
        long seedA = 0x123456789ABCDEF0L;
        long seedB = 0x0FEDCBA987654321L;
        InstrumentPatternConfig cfg = new InstrumentPatternConfig(
                ActivationPolicy.PATTERN_SELECTS_AURA, null, null, null, null,
                Map.of(), InstrumentPatternConfig.GeneratorRule.ofLength(5));

        PatternGenerator.GenerationResult resForward = PatternGenerator.resolve(
                seedA, "stationary", "genshinstrument:windsong_lyre", NoteDomain.GRID_3X7,
                List.of("zephyrs_blessing", "zephyrs_wrath"), cfg, ActivationPolicy.PATTERN_SELECTS_AURA, 5);
        PatternGenerator.GenerationResult resReversed = PatternGenerator.resolve(
                seedA, "stationary", "genshinstrument:windsong_lyre", NoteDomain.GRID_3X7,
                List.of("zephyrs_wrath", "zephyrs_blessing"), cfg, ActivationPolicy.PATTERN_SELECTS_AURA, 5);
        PatternGenerator.GenerationResult resSeedB = PatternGenerator.resolve(
                seedB, "stationary", "genshinstrument:windsong_lyre", NoteDomain.GRID_3X7,
                List.of("zephyrs_blessing", "zephyrs_wrath"), cfg, ActivationPolicy.PATTERN_SELECTS_AURA, 5);

        assertInstanceOf(PatternGenerator.GenerationResult.Ok.class, resForward);
        assertInstanceOf(PatternGenerator.GenerationResult.Ok.class, resReversed);
        assertInstanceOf(PatternGenerator.GenerationResult.Ok.class, resSeedB);

        var mapForward = ((PatternGenerator.GenerationResult.Ok) resForward).patterns();
        var mapReversed = ((PatternGenerator.GenerationResult.Ok) resReversed).patterns();
        var mapSeedB = ((PatternGenerator.GenerationResult.Ok) resSeedB).patterns();

        assertEquals(mapForward.get("zephyrs_blessing"), mapReversed.get("zephyrs_blessing"),
                "JSON/allowed list order must never change generated sequences");
        assertEquals(mapForward.get("zephyrs_wrath"), mapReversed.get("zephyrs_wrath"));
        assertNotEquals(mapForward, mapSeedB, "different world pattern seed rerolls patterns");
    }

    @Test
    void everyShippedStationaryAndMobileInstrumentGeneratesValidPlayablePrefixFreePatterns() {
        long seed = 0xCAFEBABE11223344L;
        for (ShippedMappings.Pair p : ShippedMappings.stationary().values()) {
            NoteDomain domain = NoteDomain.forInstrument(p.instrumentId(), BuffTier.STATIONARY);
            PatternGenerator.GenerationResult res = PatternGenerator.resolve(
                    seed, "stationary", p.instrumentId(), domain,
                    List.of(p.positive(), p.offensive()), InstrumentPatternConfig.NONE,
                    ActivationPolicy.PATTERN_SELECTS_AURA, 5);
            assertInstanceOf(PatternGenerator.GenerationResult.Ok.class, res, p.instrumentId());
            Map<String, List<String>> patterns = ((PatternGenerator.GenerationResult.Ok) res).patterns();
            assertEquals(2, patterns.size());
            assertTrue(PatternGenerator.validatePrefixFree(domain, patterns).isEmpty(), p.instrumentId());
            for (List<String> seq : patterns.values()) {
                assertEquals(5, seq.size());
                assertTrue(domain.defaultGeneratorAlphabet().containsAll(seq),
                        p.instrumentId() + " generated note outside default playable alphabet: " + seq);
            }
        }
        for (ShippedMappings.Pair p : ShippedMappings.mobile().values()) {
            NoteDomain domain = NoteDomain.forInstrument(p.instrumentId(), BuffTier.MOBILE);
            assertEquals(NoteDomain.MIDI_CHROMATIC, domain);
            PatternGenerator.GenerationResult res = PatternGenerator.resolve(
                    seed, "mobile", p.instrumentId(), domain,
                    List.of(p.positive(), p.offensive()), InstrumentPatternConfig.NONE,
                    ActivationPolicy.PATTERN_SELECTS_AURA, 5);
            assertInstanceOf(PatternGenerator.GenerationResult.Ok.class, res, p.instrumentId());
            Map<String, List<String>> patterns = ((PatternGenerator.GenerationResult.Ok) res).patterns();
            assertTrue(PatternGenerator.validatePrefixFree(domain, patterns).isEmpty(), p.instrumentId());
            // Mobile generated notes must all be in IM's 8 default home-row natural keys!
            List<String> imHomeKeys = List.of("C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5");
            for (List<String> seq : patterns.values()) {
                assertTrue(imHomeKeys.containsAll(seq), "IM pattern must use home-row natural keys: " + seq);
            }
        }
    }

    @Test
    void smallAlphabetExhaustsSolvableSpaceAndFailsBoundedlyWhenImpossible() {
        List<String> fourAuras = List.of("a1", "a2", "a3", "a4");
        InstrumentPatternConfig len2 = new InstrumentPatternConfig(
                ActivationPolicy.PATTERN_SELECTS_AURA, null, null, null, null,
                Map.of(), new InstrumentPatternConfig.GeneratorRule(true, 2, 2, null));

        // 2^2 = 4 length-2 sequences on Glorious Drum (DON, KA): 4 auras MUST succeed!
        PatternGenerator.GenerationResult solvable = PatternGenerator.resolve(
                99L, "stationary", "genshinstrument:glorious_drum", NoteDomain.DRUM_GLORIOUS,
                fourAuras, len2, ActivationPolicy.PATTERN_SELECTS_AURA, 2);
        assertInstanceOf(PatternGenerator.GenerationResult.Ok.class, solvable);
        assertEquals(4, ((PatternGenerator.GenerationResult.Ok) solvable).patterns().size());

        // 5 length-2 auras on a 2-token drum (5 > 2^2) is mathematically impossible -> bounded Failure!
        PatternGenerator.GenerationResult impossible = PatternGenerator.resolve(
                99L, "stationary", "genshinstrument:glorious_drum", NoteDomain.DRUM_GLORIOUS,
                List.of("a1", "a2", "a3", "a4", "a5"), len2, ActivationPolicy.PATTERN_SELECTS_AURA, 2);
        assertInstanceOf(PatternGenerator.GenerationResult.Failure.class, impossible);
    }

    @Test
    void genshinAndMidiSoundDecodersValidateHardwareBoundsAndSpoofedGridCoords() {
        // GRID_3X7: bottom row col=2,row=0 -> index 0 (L1); top row col=0,row=6 -> index 20 (H7)
        assertEquals("L1", NoteDomain.fromGenshinSound(NoteDomain.GRID_3X7, 0, 0, 0, 2));
        assertEquals("M4", NoteDomain.fromGenshinSound(NoteDomain.GRID_3X7, 10, 0, 3, 1));
        assertEquals("H7", NoteDomain.fromGenshinSound(NoteDomain.GRID_3X7, 20, 0, 6, 0));
        assertNull(NoteDomain.fromGenshinSound(NoteDomain.GRID_3X7, 20, 0, 0, 2), "mismatched gridId vs soundIndex rejected");
        assertNull(NoteDomain.fromGenshinSound(NoteDomain.GRID_3X7, 21, 0, -1, -1), "out-of-range index rejected");
        assertNull(NoteDomain.fromGenshinSound(NoteDomain.GRID_3X7, 0, 13, -1, -1), "out-of-range pitch rejected");

        // GRID_2X7 (Nightwind Horn): col=1,row=0 -> index 0 (L1); col=0,row=6 -> index 13 (H7)
        assertEquals("L1", NoteDomain.fromGenshinSound(NoteDomain.GRID_2X7, 0, 0, 0, 1));
        assertEquals("H7", NoteDomain.fromGenshinSound(NoteDomain.GRID_2X7, 13, 0, 6, 0));
        assertNull(NoteDomain.fromGenshinSound(NoteDomain.GRID_2X7, 14, 0, -1, -1));

        // Drums (no grid button identifier)
        assertEquals("D1", NoteDomain.fromGenshinSound(NoteDomain.DRUM_DJEM_2X4, 0, 0, -1, -1));
        assertEquals("D8", NoteDomain.fromGenshinSound(NoteDomain.DRUM_DJEM_2X4, 7, 0, -1, -1));
        assertEquals("DON", NoteDomain.fromGenshinSound(NoteDomain.DRUM_GLORIOUS, 0, 0, -1, -1));
        assertEquals("KA", NoteDomain.fromGenshinSound(NoteDomain.DRUM_GLORIOUS, 1, 0, -1, -1));
        assertNull(NoteDomain.fromGenshinSound(NoteDomain.DRUM_GLORIOUS, 0, 0, 0, 0), "unexpected gridId on drum rejected");

        // EMI SSTI Note Block instruments: soundIndex MUST be 0, pitch -12..+12 maps to F#3..F#5
        assertEquals("F#3", NoteDomain.fromGenshinSound(NoteDomain.GRID_NOTEBLOCK_3X8, 0, -12, 0, 2));
        assertEquals("F#4", NoteDomain.fromGenshinSound(NoteDomain.GRID_NOTEBLOCK_3X8, 0, 0, 4, 1));
        assertEquals("F#5", NoteDomain.fromGenshinSound(NoteDomain.GRID_NOTEBLOCK_3X8, 0, 12, -1, -1));
        assertNull(NoteDomain.fromGenshinSound(NoteDomain.GRID_NOTEBLOCK_3X8, 1, 0, -1, -1), "SSTI index != 0 rejected");

        // IM MIDI tones
        assertEquals("C-1", NoteDomain.fromMidiTone(0));
        assertEquals("C4", NoteDomain.fromMidiTone(60));
        assertEquals("A4", NoteDomain.fromMidiTone(69));
        assertEquals("G9", NoteDomain.fromMidiTone(127));
        assertNull(NoteDomain.fromMidiTone(-1));
        assertNull(NoteDomain.fromMidiTone(128));
    }
}

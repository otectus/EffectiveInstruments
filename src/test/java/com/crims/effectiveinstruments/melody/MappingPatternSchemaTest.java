package com.crims.effectiveinstruments.melody;

import com.crims.effectiveinstruments.aura.MappingAssembler;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Acceptance tests for mapping schema v3 melodic pattern parsing, validation,
 * round-tripping, and row-isolated lower-layer fallback (§4.1, §7 Data and sync).
 */
class MappingPatternSchemaTest {

    private static final Map<String, Boolean> STATIONARY = Map.of(
            "zephyrs_blessing", true,
            "zephyrs_wrath", true,
            "warcry_cadence", true,
            "battle_fanfare", true,
            "windstep_mobile", false
    );
    private static final MappingAssembler.PresetLookup LOOKUP = STATIONARY::get;

    private static JsonObject json(String raw) {
        return JsonParser.parseString(raw).getAsJsonObject();
    }

    @Test
    void schemaV3FixedAndGeneratedBindingsParseValidateAndRoundTrip() {
        String doc = """
                {
                  "schemaVersion": 3,
                  "genshinstrument:windsong_lyre": {
                    "default": "zephyrs_blessing",
                    "allowed": ["zephyrs_blessing", "zephyrs_wrath"],
                    "activationPolicy": "PATTERN_SELECTS_AURA",
                    "unverifiedFallback": "REQUIRE_MANUAL_VERIFIED",
                    "hintVisibility": "PROGRESS_ONLY",
                    "latchScope": "PER_INVOCATION",
                    "patterns": {
                      "zephyrs_blessing": ["M1", "M3", "M5", "H1", "M5"],
                      "zephyrs_wrath": {
                        "mode": "GENERATED",
                        "minLength": 4,
                        "maxLength": 6,
                        "alphabet": ["L1", "L2", "L4", "L5", "M1"]
                      }
                    }
                  }
                }
                """;
        MappingAssembler.Report report = new MappingAssembler.Report();
        Map<String, MappingAssembler.Entry> acc = new LinkedHashMap<>();
        List<MappingAssembler.Row> rows = MappingAssembler.parse(json(doc), "datapack test", report);
        MappingAssembler.apply(acc, rows, "datapack test", MappingAssembler.LegacyPolicy.NONE,
                LOOKUP, "stationary", 42L, ActivationPolicy.LEGACY_ACTIVITY, 5, report);

        assertTrue(report.problems.isEmpty(), report.problems.toString());
        MappingAssembler.Entry entry = acc.get("genshinstrument:windsong_lyre");
        assertNotNull(entry);
        assertEquals(ActivationPolicy.PATTERN_SELECTS_AURA, entry.patternConfig().activationPolicy());
        assertEquals(HintVisibility.PROGRESS_ONLY, entry.patternConfig().hintVisibility());
        assertEquals(PatternLatchScope.PER_INVOCATION, entry.patternConfig().latchScope());

        // Round-trip through MappingAssembler.toJson preserves every pattern field.
        JsonObject serializedRoot = new JsonObject();
        serializedRoot.addProperty("schemaVersion", 3);
        serializedRoot.add("genshinstrument:windsong_lyre",
                MappingAssembler.toJson(entry.defaultId(), entry.allowed(), entry.patternConfig()));

        MappingAssembler.Report rtReport = new MappingAssembler.Report();
        List<MappingAssembler.Row> rtRows = MappingAssembler.parse(serializedRoot, "roundtrip", rtReport);
        assertTrue(rtReport.problems.isEmpty(), rtReport.problems.toString());
        assertEquals(entry.patternConfig(), rtRows.get(0).patternConfig());
    }

    @Test
    void badPatternRowsReportProblemsAndPreserveLowerLayerMappings() {
        String baseLayer = """
                {
                  "schemaVersion": 2,
                  "genshinstrument:windsong_lyre": {
                    "default": "zephyrs_blessing",
                    "allowed": ["zephyrs_blessing", "zephyrs_wrath"]
                  },
                  "genshinstrument:glorious_drum": {
                    "default": "warcry_cadence",
                    "allowed": ["warcry_cadence", "battle_fanfare"]
                  }
                }
                """;
        // Higher layer has two broken rows:
        // 1. windsong_lyre has an ambiguous prefix ([M1, M2] is a prefix of [M1, M2, M3])
        // 2. glorious_drum tries to use grid token H7 on a 2-voice drum (DON/KA)
        String brokenOverride = """
                {
                  "schemaVersion": 3,
                  "genshinstrument:windsong_lyre": {
                    "default": "zephyrs_blessing",
                    "allowed": ["zephyrs_blessing", "zephyrs_wrath"],
                    "activationPolicy": "PATTERN_SELECTS_AURA",
                    "patterns": {
                      "zephyrs_blessing": ["M1", "M2"],
                      "zephyrs_wrath": ["M1", "M2", "M3"]
                    }
                  },
                  "genshinstrument:glorious_drum": {
                    "default": "warcry_cadence",
                    "allowed": ["warcry_cadence"],
                    "activationPolicy": "SELECTED_PATTERN",
                    "patterns": {
                      "warcry_cadence": ["DON", "H7", "KA"]
                    }
                  }
                }
                """;

        MappingAssembler.Report report = new MappingAssembler.Report();
        Map<String, MappingAssembler.Entry> acc = new LinkedHashMap<>();
        MappingAssembler.apply(acc, MappingAssembler.parse(json(baseLayer), "shipped", report),
                "shipped", MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", 1L,
                ActivationPolicy.LEGACY_ACTIVITY, 5, report);
        MappingAssembler.apply(acc, MappingAssembler.parse(json(brokenOverride), "override", report),
                "override", MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", 1L,
                ActivationPolicy.LEGACY_ACTIVITY, 5, report);

        assertEquals(2, report.problems.size(), report.problems.toString());
        assertEquals("shipped", acc.get("genshinstrument:windsong_lyre").source(),
                "ambiguous prefix override rejected; shipped row survives");
        assertEquals("shipped", acc.get("genshinstrument:glorious_drum").source(),
                "invalid domain token override rejected; shipped row survives");
    }

    @Test
    void rejectsIncompleteExplicitPatternsDisallowedAurasIncompatibleHardwareDomainAndFutureSchema() {
        MappingAssembler.Report r1 = new MappingAssembler.Report();
        Map<String, MappingAssembler.Entry> acc = new LinkedHashMap<>();

        // 1. Explicit patterns missing an allowed aura without generatePatterns -> rejected.
        String incomplete = """
                {
                  "schemaVersion": 3,
                  "genshinstrument:windsong_lyre": {
                    "default": "zephyrs_blessing",
                    "allowed": ["zephyrs_blessing", "zephyrs_wrath"],
                    "activationPolicy": "SELECTED_PATTERN",
                    "patterns": {
                      "zephyrs_blessing": ["M1", "M3", "M5"]
                    }
                  }
                }
                """;
        MappingAssembler.apply(acc, MappingAssembler.parse(json(incomplete), "incomplete", r1),
                "incomplete", MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", 1L,
                ActivationPolicy.LEGACY_ACTIVITY, 5, r1);
        assertFalse(acc.containsKey("genshinstrument:windsong_lyre"));
        assertEquals(1, r1.problems.size(), r1.problems.toString());

        // 2. Pattern targeting an aura not in allowed -> rejected.
        MappingAssembler.Report r2 = new MappingAssembler.Report();
        String disallowedPattern = """
                {
                  "schemaVersion": 3,
                  "genshinstrument:windsong_lyre": {
                    "default": "zephyrs_blessing",
                    "allowed": ["zephyrs_blessing"],
                    "activationPolicy": "SELECTED_PATTERN",
                    "patterns": {
                      "zephyrs_blessing": ["M1", "M3", "M5"],
                      "zephyrs_wrath": ["L1", "L3", "L5"]
                    }
                  }
                }
                """;
        MappingAssembler.apply(acc, MappingAssembler.parse(json(disallowedPattern), "disallowed", r2),
                "disallowed", MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", 1L,
                ActivationPolicy.LEGACY_ACTIVITY, 5, r2);
        assertFalse(acc.containsKey("genshinstrument:windsong_lyre"));
        assertEquals(1, r2.problems.size(), r2.problems.toString());

        // 3. Declaring wrong noteDomain on known hardware -> rejected.
        MappingAssembler.Report r3 = new MappingAssembler.Report();
        String wrongDomain = """
                {
                  "schemaVersion": 3,
                  "genshinstrument:glorious_drum": {
                    "default": "warcry_cadence",
                    "allowed": ["warcry_cadence"],
                    "noteDomain": "grid_3x7"
                  }
                }
                """;
        MappingAssembler.apply(acc, MappingAssembler.parse(json(wrongDomain), "wrongDomain", r3),
                "wrongDomain", MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", 1L,
                ActivationPolicy.LEGACY_ACTIVITY, 5, r3);
        assertFalse(acc.containsKey("genshinstrument:glorious_drum"));
        assertEquals(1, r3.problems.size(), r3.problems.toString());

        // 4. Schema version 4 rejected at file level.
        MappingAssembler.Report r4 = new MappingAssembler.Report();
        assertTrue(MappingAssembler.parse(json("{\"schemaVersion\":4,\"a:b\":\"zephyrs_blessing\"}"), "v4", r4).isEmpty());
        assertEquals(1, r4.problems.size());
    }
}

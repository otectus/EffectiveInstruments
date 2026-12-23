package com.crims.effectiveinstruments.aura;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Handoff §3, §6: layered mappings, row isolation, explicit single-polarity rows, legacy files. */
class MappingAssemblerTest {

    private static final Map<String, Boolean> STATIONARY = Map.of(
            "zephyrs_blessing", true, "zephyrs_wrath", true, "custom_song", true,
            "windstep_mobile", false, "echoes_of_antiquity", true, "echoes_of_decay", true);
    private static final MappingAssembler.PresetLookup LOOKUP = STATIONARY::get;

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static Map<String, MappingAssembler.Entry> apply(MappingAssembler.LegacyPolicy policy, String... docs) {
        Map<String, MappingAssembler.Entry> acc = new LinkedHashMap<>();
        MappingAssembler.Report r = new MappingAssembler.Report();
        int i = 0;
        for (String d : docs) {
            String src = "layer" + (i++);
            MappingAssembler.apply(acc, MappingAssembler.parse(json(d), src, r), src,
                    i == docs.length ? policy : MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", r);
        }
        return acc;
    }

    private static final MappingAssembler.LegacyPolicy OFFENSIVE_PENDING = new MappingAssembler.LegacyPolicy(true, Map.of(),
            id -> "zephyrs_blessing".equals(id) ? Optional.of("zephyrs_wrath") : Optional.empty(),
            "zephyrs_blessing"::equals);

    @Test
    void higherLayerReplacesTheInstrumentRow() {
        var m = apply(MappingAssembler.LegacyPolicy.NONE,
                "{\"a:lyre\":{\"default\":\"zephyrs_blessing\",\"allowed\":[\"zephyrs_wrath\"]}}",
                "{\"a:lyre\":{\"default\":\"custom_song\"}}");
        assertEquals("custom_song", m.get("a:lyre").defaultId());
        assertEquals(List.of("custom_song"), m.get("a:lyre").allowed());
        assertEquals("layer1", m.get("a:lyre").source());
    }

    @Test
    void aBadRowKeepsTheLowerLayerAndTheRest() {
        MappingAssembler.Report r = new MappingAssembler.Report();
        Map<String, MappingAssembler.Entry> acc = new LinkedHashMap<>();
        MappingAssembler.apply(acc, MappingAssembler.parse(json("{\"a:lyre\":\"zephyrs_blessing\",\"a:koto\":\"custom_song\"}"), "low", r),
                "low", MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", r);
        MappingAssembler.apply(acc, MappingAssembler.parse(json(
                "{\"a:lyre\":\"missing_aura\",\"a:koto\":{\"default\":\"windstep_mobile\"},\"BAD KEY\":\"x\"}"), "high", r),
                "high", MappingAssembler.LegacyPolicy.NONE, LOOKUP, "stationary", r);
        assertEquals("zephyrs_blessing", acc.get("a:lyre").defaultId());
        assertEquals("custom_song", acc.get("a:koto").defaultId(), "wrong-tier default rejected");
        assertEquals(3, r.problems.size(), r.problems.toString());
    }

    @Test
    void explicitSinglePolarityRowStaysSinglePolarity() {
        var m = apply(MappingAssembler.LegacyPolicy.NONE, "{\"a:lyre\":{\"default\":\"zephyrs_blessing\",\"allowed\":[]}}");
        assertEquals(List.of("zephyrs_blessing"), m.get("a:lyre").allowed());
    }

    @Test
    void preOffensiveLegacyFileGainsTheShippedCounterpartOnly() {
        var m = apply(OFFENSIVE_PENDING, "{\"a:lyre\":\"zephyrs_blessing\",\"a:koto\":\"custom_song\"}");
        assertEquals(List.of("zephyrs_blessing", "zephyrs_wrath"), m.get("a:lyre").allowed());
        assertEquals(List.of("custom_song"), m.get("a:koto").allowed(), "custom ids are left alone");
    }

    @Test
    void legacyExpansionIsRepeatable() {
        var once = apply(OFFENSIVE_PENDING, "{\"a:lyre\":\"zephyrs_blessing\"}");
        var twice = apply(OFFENSIVE_PENDING, "{\"a:lyre\":{\"default\":\"zephyrs_blessing\",\"allowed\":[\"zephyrs_blessing\",\"zephyrs_wrath\"]}}");
        assertEquals(once.get("a:lyre").allowed(), twice.get("a:lyre").allowed());
    }

    @Test
    void untouchedPre144SharedDefaultDefersToTheLowerLayer() {
        MappingAssembler.LegacyPolicy pre144 = new MappingAssembler.LegacyPolicy(false,
                Map.of("e:harp", "zephyrs_blessing"),
                id -> "zephyrs_blessing".equals(id) ? Optional.of("zephyrs_wrath") : Optional.empty(), id -> true);
        var m = apply(pre144, "{\"e:harp\":{\"default\":\"echoes_of_antiquity\",\"allowed\":[\"echoes_of_decay\"]}}",
                "{\"e:harp\":\"zephyrs_blessing\"}");
        assertEquals("echoes_of_antiquity", m.get("e:harp").defaultId());
        var custom = apply(pre144, "{\"e:harp\":{\"default\":\"echoes_of_antiquity\"}}",
                "{\"e:harp\":{\"default\":\"zephyrs_blessing\",\"allowed\":[\"custom_song\"]}}");
        assertEquals("zephyrs_blessing", custom.get("e:harp").defaultId(), "a customised row is kept");
    }

    @Test
    void newerSchemaRejectsTheWholeFile() {
        MappingAssembler.Report r = new MappingAssembler.Report();
        assertTrue(MappingAssembler.parse(json("{\"schemaVersion\":9,\"a:lyre\":\"x\"}"), "f", r).isEmpty());
        assertEquals(1, r.problems.size());
    }

    @Test
    void bareKeysGetTheMinecraftNamespace() {
        MappingAssembler.Report r = new MappingAssembler.Report();
        assertEquals("minecraft:note_block", MappingAssembler.parse(json("{\"note_block\":\"x\"}"), "f", r).get(0).instrument());
    }
}

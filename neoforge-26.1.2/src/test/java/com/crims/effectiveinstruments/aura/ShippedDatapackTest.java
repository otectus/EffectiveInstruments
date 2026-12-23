package com.crims.effectiveinstruments.aura;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.7.0: the pack-generated defaults shipped in the jar
 * ({@code data/effectiveinstruments/effectiveinstruments/aura/}) must equal what the
 * single-source Java tables produce: 84 presets, 31 stationary + 11 mobile mappings,
 * 42 durability rows. Run with {@code -PregenerateShippedData=true} to rewrite them.
 */
class ShippedDatapackTest {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static Path auraDir() {
        String root = System.getProperty("ei.projectDir", ".");
        return Path.of(root, "src/main/resources/data/effectiveinstruments/effectiveinstruments/aura");
    }

    private static Map<Path, JsonObject> expected() {
        Map<Path, JsonObject> out = new LinkedHashMap<>();
        Path dir = auraDir();
        for (ShippedAuraDefaults.ShippedPreset p : ShippedAuraDefaults.all()) {
            out.put(dir.resolve("presets").resolve(p.id() + ".json"), AuraJsonLoader.shippedDefaultJson(p));
        }
        out.put(dir.resolve("instrument_map/effectiveinstruments.json"), ShippedMappings.stationaryMappingJson());
        out.put(dir.resolve("mobile_instrument_map/effectiveinstruments.json"), ShippedMappings.mobileMappingJson());
        out.put(dir.resolve("durability/effectiveinstruments.json"), ShippedMappings.durabilityJson());
        return out;
    }

    @Test
    void shippedDataMatchesTheJavaTables() throws IOException {
        Map<Path, JsonObject> expected = expected();
        if (Boolean.getBoolean("ei.regenerateShippedData")) {
            Path presets = auraDir().resolve("presets");
            if (Files.isDirectory(presets)) {
                try (Stream<Path> s = Files.list(presets)) {
                    for (Path p : s.toList()) Files.delete(p);
                }
            }
            for (Map.Entry<Path, JsonObject> e : expected.entrySet()) {
                Files.createDirectories(e.getKey().getParent());
                Files.writeString(e.getKey(), GSON.toJson(e.getValue()) + "\n", StandardCharsets.UTF_8);
            }
        }
        for (Map.Entry<Path, JsonObject> e : expected.entrySet()) {
            assertTrue(Files.exists(e.getKey()), "missing shipped file " + e.getKey()
                    + " — run ./gradlew test -PregenerateShippedData=true");
            JsonElement actual = JsonParser.parseString(Files.readString(e.getKey(), StandardCharsets.UTF_8));
            assertEquals(e.getValue(), actual, "shipped file drifted from the Java tables: " + e.getKey());
        }
        Set<String> onDisk;
        try (Stream<Path> s = Files.list(auraDir().resolve("presets"))) {
            onDisk = s.map(p -> p.getFileName().toString()).collect(Collectors.toCollection(TreeSet::new));
        }
        Set<String> wanted = ShippedAuraDefaults.all().stream().map(p -> p.id() + ".json")
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(wanted, onDisk, "unexpected or missing preset files");
    }

    @Test
    void expectedCountsMatchThePublishedRelease() {
        assertEquals(84, ShippedAuraDefaults.all().size());
        assertEquals(31, ShippedMappings.stationary().size());
        assertEquals(11, ShippedMappings.mobile().size());
        assertEquals(42, ShippedMappings.durability().size());
    }

    @Test
    void everyShippedPairResolvesToShippedPresetsOfTheRightTier() {
        Map<String, ShippedAuraDefaults.ShippedPreset> byId = new LinkedHashMap<>();
        for (ShippedAuraDefaults.ShippedPreset p : ShippedAuraDefaults.all()) byId.put(p.id(), p);
        for (ShippedMappings.Pair pair : ShippedMappings.stationary().values()) {
            assertTrue(byId.containsKey(pair.positive()) && !byId.get(pair.positive()).offensive(), pair.toString());
            assertTrue(byId.containsKey(pair.offensive()) && byId.get(pair.offensive()).offensive(), pair.toString());
            assertEquals(ShippedAuraDefaults.Tier.STATIONARY, byId.get(pair.positive()).tier());
            assertEquals(ShippedAuraDefaults.Tier.STATIONARY, byId.get(pair.offensive()).tier());
        }
        for (ShippedMappings.Pair pair : ShippedMappings.mobile().values()) {
            assertEquals(ShippedAuraDefaults.Tier.MOBILE, byId.get(pair.positive()).tier(), pair.toString());
            assertEquals(ShippedAuraDefaults.Tier.MOBILE, byId.get(pair.offensive()).tier(), pair.toString());
        }
        Set<String> instruments = new TreeSet<>(ShippedMappings.stationary().keySet());
        instruments.addAll(ShippedMappings.mobile().keySet());
        assertEquals(instruments, new TreeSet<>(ShippedMappings.durability().keySet()));
    }

    @Test
    void everyShippedAuraHasAUniqueEffectCombination() {
        Map<String, String> seen = new LinkedHashMap<>();
        for (ShippedAuraDefaults.ShippedPreset p : ShippedAuraDefaults.all()) {
            String key = p.effects().stream().map(e -> e.effectId() + "@" + e.amplifier()).sorted()
                    .collect(Collectors.joining(","));
            String other = seen.put(key, p.id());
            assertTrue(other == null, p.id() + " shares its effects (" + key + ") with " + other);
        }
        assertEquals(84, seen.size());
    }

    @Test
    void preUniquenessVersionsAreStillUntouchedDefaults() {
        // The nine mobile presets changed in 1.7.0 still recognise the single-effect
        // files 1.3.0–1.6.x generated, so unedited old files upgrade instead of
        // being kept as customisations.
        Map<String, String> old = Map.of(
                "windstep_mobile", "minecraft:speed", "traveler_hum_mobile", "minecraft:luck",
                "hearthsong_mobile", "minecraft:regeneration", "march_tap_mobile", "minecraft:speed",
                "winters_chill_mobile", "minecraft:slowness", "war_drum_mobile", "minecraft:slowness",
                "battle_march_mobile", "minecraft:weakness", "war_cry_mobile", "minecraft:weakness",
                "soul_tremor_mobile", "minecraft:wither");
        for (Map.Entry<String, String> e : old.entrySet()) {
            ShippedAuraDefaults.ShippedPreset now = ShippedAuraDefaults.byId(e.getKey()).orElseThrow();
            ShippedAuraDefaults.ShippedPreset before = new ShippedAuraDefaults.ShippedPreset(now.id(), now.displayName(),
                    now.description(), now.color(), now.durationTicks(), now.sortOrder(), now.offensive(), now.tier(),
                    java.util.List.of(new ShippedAuraDefaults.Effect(e.getValue(), 0)), now.showInSelector());
            assertTrue(ShippedAuraDefaults.isRecognizedDefault(now.id(), before.fingerprint()), e.getKey());
            assertTrue(ShippedAuraDefaults.isRecognizedDefault(now.id(), now.fingerprint()), e.getKey());
            assertEquals(e.getValue(), now.effects().get(0).effectId(), "primary effect (and icon) unchanged");
        }
        // Something that was never shipped is not recognised.
        ShippedAuraDefaults.ShippedPreset w = ShippedAuraDefaults.byId("windstep_mobile").orElseThrow();
        ShippedAuraDefaults.ShippedPreset edited = new ShippedAuraDefaults.ShippedPreset(w.id(), w.displayName(),
                w.description(), w.color(), w.durationTicks(), w.sortOrder(), w.offensive(), w.tier(),
                java.util.List.of(new ShippedAuraDefaults.Effect("minecraft:speed", 1)), w.showInSelector());
        assertTrue(!ShippedAuraDefaults.isRecognizedDefault(w.id(), edited.fingerprint()));
    }
}

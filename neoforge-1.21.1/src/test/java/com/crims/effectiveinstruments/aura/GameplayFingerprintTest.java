package com.crims.effectiveinstruments.aura;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The replacement layer's untouched-default test, exercised against the production
 * generator ({@link AuraJsonLoader#shippedDefaultJson}) and the production
 * fingerprint: generated files are recognized, cosmetic edits and implicit-vs-
 * explicit defaults are ignored, gameplay edits are not.
 */
class GameplayFingerprintTest {

    @Test
    void everyGeneratedDefaultIsRecognized() {
        assertEquals(84, ShippedAuraDefaults.all().size());
        for (ShippedAuraDefaults.ShippedPreset p : ShippedAuraDefaults.all()) {
            JsonObject json = AuraJsonLoader.shippedDefaultJson(p);
            String fp = GameplayFingerprint.of(json);
            assertTrue(ShippedAuraDefaults.isRecognizedDefault(p.id(), fp), p.id() + " → " + fp);
            assertEquals(GameplayFingerprint.digest(fp),
                    json.getAsJsonObject("_provenance").get("gameplayFingerprint").getAsString(), p.id());
        }
    }

    @Test
    void pre161FilesWithoutProvenanceAreRecognized() {
        // A 1.4.x–1.6.0 file is the same body minus _provenance (and declares v2).
        for (ShippedAuraDefaults.ShippedPreset p : ShippedAuraDefaults.all()) {
            JsonObject json = AuraJsonLoader.shippedDefaultJson(p);
            json.remove("_provenance");
            assertTrue(ShippedAuraDefaults.isRecognizedDefault(p.id(), GameplayFingerprint.of(json)), p.id());
        }
    }

    @Test
    void cosmeticEditsAndExplicitDefaultsStillCountAsUntouched() {
        ShippedAuraDefaults.ShippedPreset p = ShippedAuraDefaults.byId("zephyrs_blessing").orElseThrow();
        JsonObject json = AuraJsonLoader.shippedDefaultJson(p);
        json.addProperty("displayName", "My Breeze");
        json.addProperty("description", "Custom text");
        json.addProperty("color", "000000");
        json.addProperty("icon", "mymod:textures/x.png");
        json.addProperty("sortOrder", 999);
        json.addProperty("enabled", false);
        json.addProperty("showInSelector", false);
        // Implicit defaults made explicit + field order changed.
        JsonArray tiers = new JsonArray();
        tiers.add("STATIONARY");
        json.add("tiers", tiers);
        json.addProperty("polarity", "buff");
        json.addProperty("schemaVersion", 1);
        assertTrue(ShippedAuraDefaults.isRecognizedDefault(p.id(), GameplayFingerprint.of(json)));
    }

    @Test
    void gameplayEditsAreCustomizations() {
        ShippedAuraDefaults.ShippedPreset p = ShippedAuraDefaults.byId("bloom_veil").orElseThrow();
        String base = GameplayFingerprint.of(AuraJsonLoader.shippedDefaultJson(p));

        JsonObject amp = AuraJsonLoader.shippedDefaultJson(p);
        amp.getAsJsonArray("effects").get(0).getAsJsonObject().addProperty("amplifier", 2);
        assertNotEquals(base, GameplayFingerprint.of(amp), "amplifier");

        JsonObject dur = AuraJsonLoader.shippedDefaultJson(p);
        dur.addProperty("durationTicks", 300);
        assertNotEquals(base, GameplayFingerprint.of(dur), "duration");

        JsonObject rad = AuraJsonLoader.shippedDefaultJson(p);
        rad.addProperty("radius", 6);
        assertNotEquals(base, GameplayFingerprint.of(rad), "radius");

        JsonObject pol = AuraJsonLoader.shippedDefaultJson(p);
        pol.addProperty("polarity", "negative");
        assertNotEquals(base, GameplayFingerprint.of(pol), "polarity");

        JsonObject tier = AuraJsonLoader.shippedDefaultJson(p);
        JsonArray both = new JsonArray();
        both.add("stationary");
        both.add("mobile");
        tier.add("tiers", both);
        assertNotEquals(base, GameplayFingerprint.of(tier), "tiers");

        JsonObject extra = AuraJsonLoader.shippedDefaultJson(p);
        JsonObject e = new JsonObject();
        e.addProperty("effect", "minecraft:speed");
        extra.getAsJsonArray("effects").add(e);
        assertNotEquals(base, GameplayFingerprint.of(extra), "added effect");

        JsonObject action = AuraJsonLoader.shippedDefaultJson(p);
        action.add("action", JsonParser.parseString("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\"}"));
        assertNotEquals(base, GameplayFingerprint.of(action), "explicit action");
    }

    @Test
    void effectOrderAndNamespaceOmissionAreNormalized() {
        JsonObject a = JsonParser.parseString("{\"effects\":[{\"effect\":\"minecraft:speed\"},{\"effect\":\"luck\",\"amplifier\":1}]}")
                .getAsJsonObject();
        JsonObject b = JsonParser.parseString("{\"effects\":[{\"effect\":\"minecraft:luck\",\"amplifier\":1},{\"effect\":\"minecraft:speed\",\"amplifier\":0}]}")
                .getAsJsonObject();
        assertEquals(GameplayFingerprint.of(a), GameplayFingerprint.of(b));
    }

    @Test
    void outOfRangeValuesNormalizeLikeTheLoaderClamps() {
        JsonObject big = JsonParser.parseString("{\"durationTicks\":99999,\"radius\":500,\"effects\":[{\"effect\":\"minecraft:speed\",\"amplifier\":9}]}")
                .getAsJsonObject();
        JsonObject clamped = JsonParser.parseString("{\"durationTicks\":6000,\"radius\":64,\"effects\":[{\"effect\":\"minecraft:speed\",\"amplifier\":4}]}")
                .getAsJsonObject();
        assertEquals(GameplayFingerprint.of(clamped), GameplayFingerprint.of(big));
    }

    @Test
    void unknownIdsAreNotShipped() {
        assertFalse(ShippedAuraDefaults.isShippedId("sanctuary_song"));
        assertFalse(ShippedAuraDefaults.isRecognizedDefault("sanctuary_song", "anything"));
        // The 1.1.0-era generic presets are not part of the instrument catalog.
        assertFalse(ShippedAuraDefaults.isShippedId("soothing_hymn"));
    }
}

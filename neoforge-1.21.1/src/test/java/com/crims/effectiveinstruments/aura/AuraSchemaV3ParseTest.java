package com.crims.effectiveinstruments.aura;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Schema-3 parsing against the production loader ({@link AuraJsonLoader#parseObject}
 * / {@link AuraJsonLoader#parseAction}). These shapes never touch the mob-effect
 * registry, so they run without a Minecraft bootstrap.
 */
class AuraSchemaV3ParseTest {

    private static AuraJsonLoader.ParseOutcome parse(String id, String json) {
        return AuraJsonLoader.parseObject(id, id + ".json", JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void spellOnlyPresetLoadsWithoutDummyEffects() {
        AuraJsonLoader.ParseOutcome out = parse("sanctuary_song", """
                {
                  "schemaVersion": 3,
                  "displayName": "Sanctuary Song",
                  "description": "Create a healing circle around the musician.",
                  "color": "E9C979",
                  "enabled": true,
                  "tiers": ["STATIONARY"],
                  "polarity": "POSITIVE",
                  "radius": -1,
                  "showInSelector": true,
                  "action": {
                    "type": "irons_spell",
                    "spell": "irons_spellbooks:healing_circle",
                    "spellLevel": 1,
                    "placement": "PERFORMER_GROUND",
                    "minimumIntervalTicks": 100
                  }
                }""");
        AuraPreset p = assertInstanceOf(AuraJsonLoader.ParseOutcome.Ok.class, out).preset();
        assertTrue(p.isSpell());
        assertTrue(p.effects().isEmpty(), "spell presets carry no legacy effects");
        AuraAction.SpellCast a = p.spellAction();
        assertNotNull(a);
        assertEquals("irons_spellbooks:healing_circle", a.spellId().toString());
        assertEquals(1, a.spellLevel());
        assertEquals(AuraAction.Placement.PERFORMER_GROUND, a.placement());
        assertEquals(100, a.minimumIntervalTicks());
        assertEquals(-1, p.radiusOverride());
        assertEquals(3, p.meta().schemaVersion());
    }

    @Test
    void placementDefaultsFromTheCatalog() {
        AuraPreset field = assertInstanceOf(AuraJsonLoader.ParseOutcome.Ok.class, parse("q",
                "{\"action\":{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:earthquake\"},\"polarity\":\"negative\"}"))
                .preset();
        assertEquals(AuraAction.Placement.PERFORMER_GROUND, field.spellAction().placement());
        AuraPreset wave = assertInstanceOf(AuraJsonLoader.ParseOutcome.Ok.class, parse("w",
                "{\"action\":{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:frostwave\"},\"polarity\":\"negative\"}"))
                .preset();
        assertEquals(AuraAction.Placement.PERFORMER, wave.spellAction().placement());
    }

    @Test
    void effectsPlusActionIsAmbiguous() {
        AuraJsonLoader.ParseOutcome out = parse("both", """
                {"effects":[{"effect":"minecraft:speed"}],
                 "action":{"type":"irons_spell","spell":"irons_spellbooks:fortify"}}""");
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, out);
    }

    @Test
    void futureSchemaIsSkippedNotMalformed() {
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Skipped.class, parse("future", "{\"schemaVersion\":4}"));
    }

    @Test
    void nonIntegerSchemaIsMalformed() {
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, parse("bad", "{\"schemaVersion\":\"three\"}"));
    }

    @Test
    void noEffectsAndNoActionIsSkipped() {
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Skipped.class, parse("empty", "{\"displayName\":\"x\"}"));
    }

    @Test
    void unknownProviderValueIsMalformed() {
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, parse("p", """
                {"provider":"sorcery","action":{"type":"irons_spell","spell":"irons_spellbooks:fortify"}}"""));
    }

    @Test
    void providerOverrideIsParsed() {
        AuraPreset p = assertInstanceOf(AuraJsonLoader.ParseOutcome.Ok.class, parse("p", """
                {"provider":"legacy","action":{"type":"irons_spell","spell":"irons_spellbooks:fortify"}}""")).preset();
        assertEquals(PresetMetadata.ProviderOverride.LEGACY, p.meta().providerOverride());
    }

    @Test
    void actionValidation() {
        assertError("{\"type\":\"command\",\"spell\":\"irons_spellbooks:fortify\"}");
        assertError("{\"spell\":\"irons_spellbooks:fortify\"}");
        assertError("{\"type\":\"irons_spell\"}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"no_namespace\"}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"Bad:ID\"}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\",\"spellLevel\":0}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\",\"spellLevel\":101}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\",\"spellLevel\":1.5}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\",\"placement\":\"CURSOR\"}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\",\"minimumIntervalTicks\":-1}");
        assertError("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\",\"minimumIntervalTicks\":999999}");
        assertNull(AuraJsonLoader.parseAction(obj("{\"type\":\"irons_spell\",\"spell\":\"irons_spellbooks:fortify\","
                + "\"spellLevel\":5,\"placement\":\"PERFORMER\",\"minimumIntervalTicks\":0}")).error());
    }

    @Test
    void wrongFieldTypesAreMalformed() {
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, parse("t", """
                {"durationTicks":"long","action":{"type":"irons_spell","spell":"irons_spellbooks:fortify"}}"""));
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, parse("t", """
                {"radius":1.5,"action":{"type":"irons_spell","spell":"irons_spellbooks:fortify"}}"""));
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, parse("t", """
                {"enabled":"yes","action":{"type":"irons_spell","spell":"irons_spellbooks:fortify"}}"""));
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, parse("t", """
                {"action":"irons_spellbooks:fortify"}"""));
        assertInstanceOf(AuraJsonLoader.ParseOutcome.Malformed.class, parse("t", """
                {"effects":{"effect":"minecraft:speed"}}"""));
    }

    private static void assertError(String action) {
        AuraJsonLoader.ActionParse r = AuraJsonLoader.parseAction(obj(action));
        assertNotNull(r.error(), action);
        assertNull(r.action(), action);
    }

    private static JsonObject obj(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }
}

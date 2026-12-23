package com.crims.effectiveinstruments.aura;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 1.7.0: single source of truth for the shipped instrument → aura pairs and the
 * shipped durability table. The pack-generated defaults under
 * {@code data/effectiveinstruments/effectiveinstruments/aura/} are produced from
 * these tables (see {@code ShippedDatapackTest}, which fails when the checked-in
 * JSON drifts from them), and the legacy-override interpretation in
 * {@link InstrumentAuraMapping} / {@link MobileInstrumentAuraMapping} uses the
 * same pairs to recognise untouched pre-1.4 defaults.
 *
 * <p>Insertion order is the published order (backend, then the original table
 * order) so generated files are stable byte for byte.
 */
public final class ShippedMappings {

    /** One shipped instrument: its positive default and offensive counterpart. */
    public record Pair(String instrumentId, String positive, String offensive) {}

    /** One shipped durability row. */
    public record DurabilityRow(String instrumentId, int maxDurability, String repairMaterial, int repairPerUnit) {}

    private static final Map<String, Pair> STATIONARY = new LinkedHashMap<>();
    private static final Map<String, Pair> MOBILE = new LinkedHashMap<>();
    private static final Map<String, DurabilityRow> DURABILITY = new LinkedHashMap<>();
    /**
     * Stationary defaults shipped by 1.2.0–1.4.3, where the 16 EMI note-block
     * variants shared the core instruments' auras (identical in every release of
     * that range). Only entries that differ from the current canonical table are
     * listed. A config override row still carrying one of these values is an
     * untouched legacy default, not a customization.
     */
    private static final Map<String, String> LEGACY_PRE_144_STATIONARY = new LinkedHashMap<>();

    private static void s(String instrument, String positive, String offensive) {
        STATIONARY.put(instrument, new Pair(instrument, positive, offensive));
    }

    private static void m(String instrument, String positive, String offensive) {
        MOBILE.put(instrument, new Pair(instrument, positive, offensive));
    }

    private static void d(String instrument, int max, String material, int perUnit) {
        DURABILITY.put(instrument, new DurabilityRow(instrument, max, material, perUnit));
    }

    static {
        // Genshin Instruments (7)
        s("genshinstrument:windsong_lyre", "zephyrs_blessing", "zephyrs_wrath");
        s("genshinstrument:vintage_lyre", "echoes_of_antiquity", "echoes_of_decay");
        s("genshinstrument:floral_zither", "bloom_veil", "withering_bloom");
        s("genshinstrument:glorious_drum", "warcry_cadence", "battle_fanfare");
        s("genshinstrument:nightwind_horn", "moonlit_passage", "ebon_dirge");
        s("genshinstrument:ukulele", "sunkissed_serenade", "mischief_melody");
        s("genshinstrument:djem_djem_drum", "rhythm_of_the_earth", "earth_tremor");
        // Even More Instruments core (8)
        s("evenmoreinstruments:guitar", "wanderers_anthem", "storm_drifter");
        s("evenmoreinstruments:keyboard", "harmonic_resonance", "discordant_chord");
        s("evenmoreinstruments:koto", "tranquil_current", "fathomless_pull");
        s("evenmoreinstruments:pipa", "silk_road_vigor", "winds_of_war");
        s("evenmoreinstruments:saxophone", "smoky_allure", "bleeding_note");
        s("evenmoreinstruments:shamisen", "ghost_flame", "spectral_wail");
        s("evenmoreinstruments:trombone", "bulwark_fanfare", "obsidian_blast");
        s("evenmoreinstruments:violin", "heartstring_aria", "dirge_of_grief");
        // Even More Instruments note-block variants (16)
        s("evenmoreinstruments:harp_note_block_instrument", "skyward_zephyr", "skyward_blight");
        s("evenmoreinstruments:bass_note_block_instrument", "rumbling_anthem", "rumbling_curse");
        s("evenmoreinstruments:basedrum_note_block_instrument", "thunderous_cadence", "thunderous_dirge");
        s("evenmoreinstruments:snare_note_block_instrument", "drumline_vigor", "drumline_blight");
        s("evenmoreinstruments:hat_note_block_instrument", "artisan_tempo", "artisan_curse");
        s("evenmoreinstruments:bell_note_block_instrument", "chiming_revival", "tolling_entropy");
        s("evenmoreinstruments:chime_note_block_instrument", "starlit_grace", "starlit_malice");
        s("evenmoreinstruments:flute_note_block_instrument", "fleetfoot_lilt", "fleetfoot_fall");
        s("evenmoreinstruments:guitar_note_block_instrument", "troubadour_march", "troubadour_dirge");
        s("evenmoreinstruments:xylophone_note_block_instrument", "craftwork_rondo", "craftwork_rot");
        s("evenmoreinstruments:iron_xylophone_note_block_instrument", "ironwright_anthem", "ironwright_curse");
        s("evenmoreinstruments:cow_bell_note_block_instrument", "pasture_serenade", "pasture_rot");
        s("evenmoreinstruments:didgeridoo_note_block_instrument", "hearthlight_drone", "hearthshade_dirge");
        s("evenmoreinstruments:bit_note_block_instrument", "pixel_pulse", "pixel_rot");
        s("evenmoreinstruments:banjo_note_block_instrument", "wayfinders_reel", "wayfinders_lament");
        s("evenmoreinstruments:pling_note_block_instrument", "bellwether_toll", "bellwether_rot");

        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:harp_note_block_instrument", "zephyrs_blessing");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:bass_note_block_instrument", "wanderers_anthem");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:basedrum_note_block_instrument", "warcry_cadence");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:snare_note_block_instrument", "rhythm_of_the_earth");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:hat_note_block_instrument", "rhythm_of_the_earth");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:bell_note_block_instrument", "sunkissed_serenade");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:chime_note_block_instrument", "moonlit_passage");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:flute_note_block_instrument", "zephyrs_blessing");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:guitar_note_block_instrument", "wanderers_anthem");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:xylophone_note_block_instrument", "harmonic_resonance");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:iron_xylophone_note_block_instrument", "harmonic_resonance");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:cow_bell_note_block_instrument", "sunkissed_serenade");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:didgeridoo_note_block_instrument", "moonlit_passage");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:bit_note_block_instrument", "harmonic_resonance");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:banjo_note_block_instrument", "sunkissed_serenade");
        LEGACY_PRE_144_STATIONARY.put("evenmoreinstruments:pling_note_block_instrument", "harmonic_resonance");

        // Immersive Melodies (11)
        m("immersive_melodies:flute", "windstep_mobile", "gale_shock_mobile");
        m("immersive_melodies:lute", "traveler_hum_mobile", "calamitys_chant_mobile");
        m("immersive_melodies:piano", "measured_tempo_mobile", "iron_hammer_mobile");
        m("immersive_melodies:vielle", "hearthsong_mobile", "winters_chill_mobile");
        m("immersive_melodies:didgeridoo", "earthpulse_mobile", "stone_ward_mobile");
        m("immersive_melodies:bagpipe", "steadfast_drone_mobile", "battle_march_mobile");
        m("immersive_melodies:trumpet", "brass_call_mobile", "war_cry_mobile");
        m("immersive_melodies:tiny_drum", "march_tap_mobile", "war_drum_mobile");
        m("immersive_melodies:triangle", "clear_ping_mobile", "echoing_chill_mobile");
        m("immersive_melodies:handpan", "stillwater_mobile", "abyssal_rattle_mobile");
        m("immersive_melodies:ender_bass", "shade_resonance_mobile", "soul_tremor_mobile");

        // Durability (42). 1.4.5 scale: 800 / 1200 / 1600, repair ≈ 1/5 of max.
        d("genshinstrument:windsong_lyre", 1200, "minecraft:phantom_membrane", 240);
        d("genshinstrument:vintage_lyre", 1200, "minecraft:gold_ingot", 240);
        d("genshinstrument:floral_zither", 1200, "minecraft:leather", 240);
        d("genshinstrument:glorious_drum", 1600, "minecraft:leather", 320);
        d("genshinstrument:nightwind_horn", 1200, "minecraft:ender_pearl", 240);
        d("genshinstrument:ukulele", 800, "minecraft:string", 160);
        d("genshinstrument:djem_djem_drum", 1600, "minecraft:leather", 320);
        d("evenmoreinstruments:guitar", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:keyboard", 1600, "minecraft:redstone", 320);
        d("evenmoreinstruments:koto", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:pipa", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:saxophone", 1200, "minecraft:copper_ingot", 240);
        d("evenmoreinstruments:shamisen", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:trombone", 1600, "minecraft:copper_ingot", 320);
        d("evenmoreinstruments:violin", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:harp_note_block_instrument", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:bass_note_block_instrument", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:basedrum_note_block_instrument", 1600, "minecraft:leather", 320);
        d("evenmoreinstruments:snare_note_block_instrument", 1600, "minecraft:leather", 320);
        d("evenmoreinstruments:hat_note_block_instrument", 800, "minecraft:leather", 160);
        d("evenmoreinstruments:bell_note_block_instrument", 1200, "minecraft:gold_ingot", 240);
        d("evenmoreinstruments:chime_note_block_instrument", 800, "minecraft:iron_ingot", 160);
        d("evenmoreinstruments:flute_note_block_instrument", 800, "minecraft:feather", 160);
        d("evenmoreinstruments:guitar_note_block_instrument", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:xylophone_note_block_instrument", 1200, "minecraft:copper_ingot", 240);
        d("evenmoreinstruments:iron_xylophone_note_block_instrument", 1200, "minecraft:iron_ingot", 240);
        d("evenmoreinstruments:cow_bell_note_block_instrument", 800, "minecraft:copper_ingot", 160);
        d("evenmoreinstruments:didgeridoo_note_block_instrument", 1200, "minecraft:bamboo", 240);
        d("evenmoreinstruments:bit_note_block_instrument", 1200, "minecraft:redstone", 240);
        d("evenmoreinstruments:banjo_note_block_instrument", 1200, "minecraft:string", 240);
        d("evenmoreinstruments:pling_note_block_instrument", 1200, "minecraft:redstone", 240);
        d("immersive_melodies:flute", 800, "minecraft:feather", 160);
        d("immersive_melodies:lute", 1200, "minecraft:string", 240);
        d("immersive_melodies:piano", 1600, "minecraft:redstone", 320);
        d("immersive_melodies:vielle", 1200, "minecraft:string", 240);
        d("immersive_melodies:didgeridoo", 1200, "minecraft:bamboo", 240);
        d("immersive_melodies:bagpipe", 1600, "minecraft:leather", 320);
        d("immersive_melodies:trumpet", 1600, "minecraft:copper_ingot", 320);
        d("immersive_melodies:tiny_drum", 800, "minecraft:leather", 160);
        d("immersive_melodies:triangle", 800, "minecraft:iron_ingot", 160);
        d("immersive_melodies:handpan", 1600, "minecraft:iron_ingot", 320);
        d("immersive_melodies:ender_bass", 1600, "minecraft:ender_pearl", 320);
    }

    public static Map<String, Pair> stationary() {
        return Collections.unmodifiableMap(STATIONARY);
    }

    public static Map<String, Pair> mobile() {
        return Collections.unmodifiableMap(MOBILE);
    }

    /** Pre-1.4.4 shared stationary defaults (instrument → positive), differing entries only. */
    public static Map<String, String> legacyPre144Stationary() {
        return Collections.unmodifiableMap(LEGACY_PRE_144_STATIONARY);
    }

    public static Map<String, DurabilityRow> durability() {
        return Collections.unmodifiableMap(DURABILITY);
    }

    /** Shipped offensive counterpart of a shipped positive id (either tier). */
    public static Optional<String> offensiveCounterpart(String positiveId) {
        for (Pair p : STATIONARY.values()) if (p.positive().equals(positiveId)) return Optional.of(p.offensive());
        for (Pair p : MOBILE.values()) if (p.positive().equals(positiveId)) return Optional.of(p.offensive());
        return Optional.empty();
    }

    /** True when {@code id} is the positive half of any shipped pair. */
    public static boolean isShippedPositive(String id) {
        return offensiveCounterpart(id).isPresent();
    }

    /** True when {@code id} appears in any shipped pair (either polarity). */
    public static boolean isShippedPairMember(String id) {
        for (Pair p : STATIONARY.values()) if (p.positive().equals(id) || p.offensive().equals(id)) return true;
        for (Pair p : MOBILE.values()) if (p.positive().equals(id) || p.offensive().equals(id)) return true;
        return false;
    }

    // --- Pack-generated defaults (schema 2 mapping files, schema 1 durability) ---

    /** {@code instrument_map/effectiveinstruments.json} body. */
    public static JsonObject stationaryMappingJson() {
        return mappingJson(STATIONARY,
                "Shipped stationary instrument → aura mapping. Override an instrument by shipping the same key in "
                        + "your own datapack (data/<namespace>/effectiveinstruments/aura/instrument_map/<file>.json).");
    }

    /** {@code mobile_instrument_map/effectiveinstruments.json} body. */
    public static JsonObject mobileMappingJson() {
        return mappingJson(MOBILE,
                "Shipped Immersive Melodies instrument → mobile aura mapping. Override an instrument by shipping the "
                        + "same key in data/<namespace>/effectiveinstruments/aura/mobile_instrument_map/<file>.json.");
    }

    private static JsonObject mappingJson(Map<String, Pair> table, String comment) {
        JsonObject root = new JsonObject();
        root.addProperty(AuraSchema.FIELD, AuraSchema.MAPPING_VERSION);
        root.addProperty("_comment", comment);
        for (Pair p : table.values()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("default", p.positive());
            JsonArray allowed = new JsonArray();
            allowed.add(p.positive());
            allowed.add(p.offensive());
            entry.add("allowed", allowed);
            root.add(p.instrumentId(), entry);
        }
        return root;
    }

    /** {@code durability/effectiveinstruments.json} body. */
    public static JsonObject durabilityJson() {
        JsonObject root = new JsonObject();
        root.addProperty(AuraSchema.FIELD, 1);
        root.addProperty("_comment",
                "Per-instrument durability. Each entry: {maxDurability, repairMaterial, repairPerUnit}. "
                        + "Set repairMaterial to \"\" to disable anvil-material repair.");
        JsonObject instruments = new JsonObject();
        for (DurabilityRow r : DURABILITY.values()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("maxDurability", r.maxDurability());
            obj.addProperty("repairMaterial", r.repairMaterial());
            obj.addProperty("repairPerUnit", r.repairPerUnit());
            instruments.add(r.instrumentId(), obj);
        }
        root.add("instruments", instruments);
        return root;
    }

    private ShippedMappings() {}
}

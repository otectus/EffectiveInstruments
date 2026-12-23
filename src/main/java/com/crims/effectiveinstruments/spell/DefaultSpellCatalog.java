package com.crims.effectiveinstruments.spell;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The 1.7.0 replacement catalog: which genuine Iron's Spells 'n Spellbooks area
 * spell each of the 84 shipped instrument auras performs when the Iron's spell
 * provider is active.
 *
 * <p>Aura ids and instrument ids are EI's canonical ids (see
 * {@code InstrumentAuraMapping} / {@code MobileInstrumentAuraMapping}); they are
 * never renamed, so per-instrument selections, allow-lists, saved references and
 * positive/offensive pairing survive. Only the effective <em>action</em> and its
 * presentation change, and only in memory.
 *
 * <p>The native collection has fewer support AOEs than EI has instruments, so a
 * genuine AOE is deliberately reused across several musical identities. No spell
 * is invented, no single-target spell is labelled an AOE, and the catalog makes no
 * claim of 84 mechanically unique spells — the instrument still matters through
 * its musical identity, the spell pairing, its tier, and its durability.
 *
 * <p>Pure Java — strings only — so catalog completeness is unit-testable.
 */
public final class DefaultSpellCatalog {

    /** Kind of native result, used for scheduling, cleanup and presentation. */
    public enum FieldKind {
        /** Immediate effect at the moment of the cast; nothing persists except status effects. */
        INSTANT,
        /** Spawns a persistent native field entity that EI owns, tracks and cleans up. */
        PERSISTENT_FIELD
    }

    /**
     * The eight validated first-release spells. Codes match the implementation
     * handoff (HC, FT, CL, FW, HS, SW, EQ, PS).
     */
    public enum CatalogSpell {
        HEALING_CIRCLE("HC", "irons_spellbooks:healing_circle", true, FieldKind.PERSISTENT_FIELD, true),
        FORTIFY("FT", "irons_spellbooks:fortify", true, FieldKind.INSTANT, false),
        CLEANSE("CL", "irons_spellbooks:cleanse", true, FieldKind.INSTANT, false),
        FROSTWAVE("FW", "irons_spellbooks:frostwave", false, FieldKind.INSTANT, false),
        HEAT_SURGE("HS", "irons_spellbooks:heat_surge", false, FieldKind.INSTANT, false),
        SHOCKWAVE("SW", "irons_spellbooks:shockwave", false, FieldKind.INSTANT, false),
        EARTHQUAKE("EQ", "irons_spellbooks:earthquake", false, FieldKind.PERSISTENT_FIELD, true),
        POISON_SPLASH("PS", "irons_spellbooks:poison_splash", false, FieldKind.PERSISTENT_FIELD, true);

        private final String code;
        private final String spellId;
        private final boolean support;
        private final FieldKind kind;
        private final boolean groundPlaced;

        CatalogSpell(String code, String spellId, boolean support, FieldKind kind, boolean groundPlaced) {
            this.code = code;
            this.spellId = spellId;
            this.support = support;
            this.kind = kind;
            this.groundPlaced = groundPlaced;
        }

        public String code() { return code; }
        public String spellId() { return spellId; }
        /** Path of the registry id, e.g. {@code healing_circle}. */
        public String spellPath() { return spellId.substring(spellId.indexOf(':') + 1); }
        public boolean support() { return support; }
        public FieldKind kind() { return kind; }
        /** True when the native spell places an area entity that needs ground placement. */
        public boolean groundPlaced() { return groundPlaced; }
        /** Translation key describing what the spell actually does when EI plays it. */
        public String descriptionKey() { return "aura.effectiveinstruments.spell_description." + spellPath(); }

        public static Optional<CatalogSpell> bySpellId(String id) {
            for (CatalogSpell s : values()) if (s.spellId.equals(id)) return Optional.of(s);
            return Optional.empty();
        }
    }

    /** Native spell level EI performs by default (clamped to the spell's legal range at cast time). */
    public static final int DEFAULT_SPELL_LEVEL = 1;

    /** One canonical instrument with its positive and offensive aura ids. */
    public record InstrumentPair(String instrumentId, boolean mobile,
                                 String positiveAuraId, CatalogSpell positiveSpell,
                                 String offensiveAuraId, CatalogSpell offensiveSpell) {}

    private static final List<InstrumentPair> PAIRS = List.of(
            // Genshin Instruments (7)
            stationary("genshinstrument:windsong_lyre", "zephyrs_blessing", CatalogSpell.HEALING_CIRCLE, "zephyrs_wrath", CatalogSpell.FROSTWAVE),
            stationary("genshinstrument:vintage_lyre", "echoes_of_antiquity", CatalogSpell.HEALING_CIRCLE, "echoes_of_decay", CatalogSpell.POISON_SPLASH),
            stationary("genshinstrument:floral_zither", "bloom_veil", CatalogSpell.FORTIFY, "withering_bloom", CatalogSpell.POISON_SPLASH),
            stationary("genshinstrument:glorious_drum", "warcry_cadence", CatalogSpell.FORTIFY, "battle_fanfare", CatalogSpell.SHOCKWAVE),
            stationary("genshinstrument:nightwind_horn", "moonlit_passage", CatalogSpell.CLEANSE, "ebon_dirge", CatalogSpell.FROSTWAVE),
            stationary("genshinstrument:ukulele", "sunkissed_serenade", CatalogSpell.CLEANSE, "mischief_melody", CatalogSpell.HEAT_SURGE),
            stationary("genshinstrument:djem_djem_drum", "rhythm_of_the_earth", CatalogSpell.FORTIFY, "earth_tremor", CatalogSpell.EARTHQUAKE),
            // Even More Instruments core (8)
            stationary("evenmoreinstruments:guitar", "wanderers_anthem", CatalogSpell.HEALING_CIRCLE, "storm_drifter", CatalogSpell.SHOCKWAVE),
            stationary("evenmoreinstruments:keyboard", "harmonic_resonance", CatalogSpell.HEALING_CIRCLE, "discordant_chord", CatalogSpell.SHOCKWAVE),
            stationary("evenmoreinstruments:koto", "tranquil_current", CatalogSpell.CLEANSE, "fathomless_pull", CatalogSpell.FROSTWAVE),
            stationary("evenmoreinstruments:pipa", "silk_road_vigor", CatalogSpell.FORTIFY, "winds_of_war", CatalogSpell.HEAT_SURGE),
            stationary("evenmoreinstruments:saxophone", "smoky_allure", CatalogSpell.HEALING_CIRCLE, "bleeding_note", CatalogSpell.HEAT_SURGE),
            stationary("evenmoreinstruments:shamisen", "ghost_flame", CatalogSpell.CLEANSE, "spectral_wail", CatalogSpell.HEAT_SURGE),
            stationary("evenmoreinstruments:trombone", "bulwark_fanfare", CatalogSpell.FORTIFY, "obsidian_blast", CatalogSpell.SHOCKWAVE),
            stationary("evenmoreinstruments:violin", "heartstring_aria", CatalogSpell.HEALING_CIRCLE, "dirge_of_grief", CatalogSpell.FROSTWAVE),
            // Even More Instruments note-block variants (16) — instrument ids, not sound names
            stationary("evenmoreinstruments:harp_note_block_instrument", "skyward_zephyr", CatalogSpell.HEALING_CIRCLE, "skyward_blight", CatalogSpell.FROSTWAVE),
            stationary("evenmoreinstruments:bass_note_block_instrument", "rumbling_anthem", CatalogSpell.FORTIFY, "rumbling_curse", CatalogSpell.EARTHQUAKE),
            stationary("evenmoreinstruments:basedrum_note_block_instrument", "thunderous_cadence", CatalogSpell.FORTIFY, "thunderous_dirge", CatalogSpell.SHOCKWAVE),
            stationary("evenmoreinstruments:snare_note_block_instrument", "drumline_vigor", CatalogSpell.FORTIFY, "drumline_blight", CatalogSpell.HEAT_SURGE),
            stationary("evenmoreinstruments:hat_note_block_instrument", "artisan_tempo", CatalogSpell.CLEANSE, "artisan_curse", CatalogSpell.FROSTWAVE),
            stationary("evenmoreinstruments:bell_note_block_instrument", "chiming_revival", CatalogSpell.CLEANSE, "tolling_entropy", CatalogSpell.SHOCKWAVE),
            stationary("evenmoreinstruments:chime_note_block_instrument", "starlit_grace", CatalogSpell.HEALING_CIRCLE, "starlit_malice", CatalogSpell.FROSTWAVE),
            stationary("evenmoreinstruments:flute_note_block_instrument", "fleetfoot_lilt", CatalogSpell.HEALING_CIRCLE, "fleetfoot_fall", CatalogSpell.FROSTWAVE),
            stationary("evenmoreinstruments:guitar_note_block_instrument", "troubadour_march", CatalogSpell.HEALING_CIRCLE, "troubadour_dirge", CatalogSpell.HEAT_SURGE),
            stationary("evenmoreinstruments:xylophone_note_block_instrument", "craftwork_rondo", CatalogSpell.CLEANSE, "craftwork_rot", CatalogSpell.POISON_SPLASH),
            stationary("evenmoreinstruments:iron_xylophone_note_block_instrument", "ironwright_anthem", CatalogSpell.FORTIFY, "ironwright_curse", CatalogSpell.SHOCKWAVE),
            stationary("evenmoreinstruments:cow_bell_note_block_instrument", "pasture_serenade", CatalogSpell.CLEANSE, "pasture_rot", CatalogSpell.POISON_SPLASH),
            stationary("evenmoreinstruments:didgeridoo_note_block_instrument", "hearthlight_drone", CatalogSpell.FORTIFY, "hearthshade_dirge", CatalogSpell.EARTHQUAKE),
            stationary("evenmoreinstruments:bit_note_block_instrument", "pixel_pulse", CatalogSpell.CLEANSE, "pixel_rot", CatalogSpell.SHOCKWAVE),
            stationary("evenmoreinstruments:banjo_note_block_instrument", "wayfinders_reel", CatalogSpell.HEALING_CIRCLE, "wayfinders_lament", CatalogSpell.HEAT_SURGE),
            stationary("evenmoreinstruments:pling_note_block_instrument", "bellwether_toll", CatalogSpell.CLEANSE, "bellwether_rot", CatalogSpell.FROSTWAVE),
            // Immersive Melodies (11, mobile tier)
            mobile("immersive_melodies:flute", "windstep_mobile", CatalogSpell.HEALING_CIRCLE, "gale_shock_mobile", CatalogSpell.FROSTWAVE),
            mobile("immersive_melodies:lute", "traveler_hum_mobile", CatalogSpell.CLEANSE, "calamitys_chant_mobile", CatalogSpell.HEAT_SURGE),
            mobile("immersive_melodies:piano", "measured_tempo_mobile", CatalogSpell.FORTIFY, "iron_hammer_mobile", CatalogSpell.SHOCKWAVE),
            mobile("immersive_melodies:vielle", "hearthsong_mobile", CatalogSpell.HEALING_CIRCLE, "winters_chill_mobile", CatalogSpell.FROSTWAVE),
            mobile("immersive_melodies:didgeridoo", "earthpulse_mobile", CatalogSpell.FORTIFY, "stone_ward_mobile", CatalogSpell.EARTHQUAKE),
            mobile("immersive_melodies:bagpipe", "steadfast_drone_mobile", CatalogSpell.FORTIFY, "battle_march_mobile", CatalogSpell.HEAT_SURGE),
            mobile("immersive_melodies:trumpet", "brass_call_mobile", CatalogSpell.FORTIFY, "war_cry_mobile", CatalogSpell.SHOCKWAVE),
            mobile("immersive_melodies:tiny_drum", "march_tap_mobile", CatalogSpell.FORTIFY, "war_drum_mobile", CatalogSpell.EARTHQUAKE),
            mobile("immersive_melodies:triangle", "clear_ping_mobile", CatalogSpell.CLEANSE, "echoing_chill_mobile", CatalogSpell.FROSTWAVE),
            mobile("immersive_melodies:handpan", "stillwater_mobile", CatalogSpell.CLEANSE, "abyssal_rattle_mobile", CatalogSpell.POISON_SPLASH),
            mobile("immersive_melodies:ender_bass", "shade_resonance_mobile", CatalogSpell.FORTIFY, "soul_tremor_mobile", CatalogSpell.HEAT_SURGE)
    );

    private static final Map<String, CatalogSpell> AURA_TO_SPELL;

    static {
        Map<String, CatalogSpell> map = new LinkedHashMap<>();
        for (InstrumentPair p : PAIRS) {
            put(map, p.positiveAuraId(), p.positiveSpell());
            put(map, p.offensiveAuraId(), p.offensiveSpell());
            if (!p.positiveSpell().support() || p.offensiveSpell().support()) {
                throw new IllegalStateException("Polarity mismatch in catalog pair " + p.instrumentId());
            }
        }
        AURA_TO_SPELL = Collections.unmodifiableMap(map);
    }

    private static void put(Map<String, CatalogSpell> map, String auraId, CatalogSpell spell) {
        if (map.put(auraId, spell) != null) {
            throw new IllegalStateException("Aura " + auraId + " mapped twice in the spell catalog");
        }
    }

    /** All 42 canonical instrument pairs, in canonical-table order. */
    public static List<InstrumentPair> pairs() {
        return PAIRS;
    }

    /** Catalog spell for a shipped aura id, or empty for custom / generic presets. */
    public static Optional<CatalogSpell> spellFor(String auraId) {
        return Optional.ofNullable(AURA_TO_SPELL.get(auraId));
    }

    /** All 84 instrument-associated aura ids covered by the catalog. */
    public static Map<String, CatalogSpell> auraToSpell() {
        return AURA_TO_SPELL;
    }

    private static InstrumentPair stationary(String instrument, String positive, CatalogSpell pSpell,
                                             String offensive, CatalogSpell oSpell) {
        return new InstrumentPair(instrument, false, positive, pSpell, offensive, oSpell);
    }

    private static InstrumentPair mobile(String instrument, String positive, CatalogSpell pSpell,
                                         String offensive, CatalogSpell oSpell) {
        return new InstrumentPair(instrument, true, positive, pSpell, offensive, oSpell);
    }

    private DefaultSpellCatalog() {}
}

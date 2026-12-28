package com.crims.effectiveinstruments.melody;

import com.crims.effectiveinstruments.aura.BuffTier;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 1.8.0: canonical note-token domains corresponding to the actual server-verified
 * note identifiers emitted by supported instrument backends.
 *
 * <p>Pure Java (zero loader/client/optional-mod imports) so server matchers, data
 * validators, command editors, and client UI hints share identical normalization.
 */
public enum NoteDomain {
    /**
     * 3 rows x 7 columns grid instruments (GI Windsong/Vintage Lyre, Floral Zither,
     * Ukulele; EMI Keyboard, Violin, Trombone, Saxophone, Guitar, Shamisen, Koto, Pipa).
     * Canonical tokens: {@code L1..L7}, {@code M1..M7}, {@code H1..H7} ({@code sound.index 0..20}).
     */
    GRID_3X7("grid_3x7"),

    /**
     * 2 rows x 7 columns held-note grid (GI Nightwind Horn).
     * Canonical tokens: {@code L1..L7}, {@code H1..H7} ({@code HeldNoteSound.index 0..13}).
     */
    GRID_2X7("grid_2x7"),

    /**
     * 2 rows x 4 columns percussion pad (GI Djem Djem Drum).
     * Canonical tokens: {@code D1..D8} ({@code sound.index 0..7}).
     */
    DRUM_DJEM_2X4("drum_djem_2x4"),

    /**
     * 2-voice taiko drum (GI Arataki's Great and Glorious Drum).
     * Canonical tokens: {@code DON} ({@code index 0}), {@code KA} ({@code index 1}).
     */
    DRUM_GLORIOUS("drum_glorious"),

    /**
     * Single-sound pitch-shifted 3x8 note-block instruments (all 16 EMI
     * {@code *_note_block_instrument} items: {@code sound.index == 0},
     * {@code meta.pitch -12..+12} corresponding to {@code F#3..F#5}).
     */
    GRID_NOTEBLOCK_3X8("grid_noteblock_3x8"),

    /**
     * Standard MIDI chromatic pitch domain ({@code tone 0..127}, {@code 60 = C4})
     * used by Immersive Melodies {@code NoteBroadcastRequest(tone, velocity)}.
     * Default generator alphabet is restricted to IM's 8 default home-row keys
     * ({@code C4..C5} natural notes) so every generated pattern is playable on an
     * unmodified keyboard.
     */
    MIDI_CHROMATIC("midi_chromatic"),

    /**
     * Open bounded token domain ({@code [A-Z0-9_#-]{1,16}}) for third-party
     * instruments integrating through {@code EffectiveInstrumentsAPI}.
     */
    CUSTOM("custom");

    public static final int MIN_GENSHIN_PITCH = -12;
    public static final int MAX_GENSHIN_PITCH = 12;
    public static final int MAX_TOKEN_LENGTH = 16;

    private static final class Tables {
        static final String[] PITCH_CLASSES = {
                "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
        };
        static final String[] DIATONIC = {"C", "D", "E", "F", "G", "A", "B"};
    }

    private static final Map<String, NoteDomain> BY_ID;
    private static final Set<String> EMI_GRID_3X7 = Set.of(
            "evenmoreinstruments:guitar",
            "evenmoreinstruments:keyboard",
            "evenmoreinstruments:keyboard_stand",
            "evenmoreinstruments:koto",
            "evenmoreinstruments:pipa",
            "evenmoreinstruments:saxophone",
            "evenmoreinstruments:shamisen",
            "evenmoreinstruments:trombone",
            "evenmoreinstruments:violin"
    );
    private static final Set<String> GI_GRID_3X7 = Set.of(
            "genshinstrument:windsong_lyre",
            "genshinstrument:vintage_lyre",
            "genshinstrument:floral_zither",
            "genshinstrument:ukulele"
    );

    private final String id;
    private final List<String> canonicalTokens;
    private final List<String> defaultAlphabet;
    private final Map<String, String> aliasToCanonical;

    NoteDomain(String id) {
        this.id = id;
        List<String> tokens = new ArrayList<>();
        List<String> defAlpha = new ArrayList<>();
        Map<String, String> aliases = new HashMap<>();
        populateDomain(id, tokens, defAlpha, aliases);
        this.canonicalTokens = Collections.unmodifiableList(tokens);
        this.defaultAlphabet = Collections.unmodifiableList(defAlpha);
        this.aliasToCanonical = Collections.unmodifiableMap(aliases);
    }

    static {
        Map<String, NoteDomain> byId = new HashMap<>();
        for (NoteDomain d : values()) {
            byId.put(d.id, d);
            byId.put(d.name(), d);
        }
        BY_ID = Collections.unmodifiableMap(byId);
    }

    private static void populateDomain(String id, List<String> tokens, List<String> defAlpha,
                                       Map<String, String> aliases) {
        switch (id) {
            case "grid_3x7" -> {
                String[] rows = {"L", "M", "H"};
                int[] octaves = {3, 4, 5};
                for (int r = 0; r < rows.length; r++) {
                    for (int i = 1; i <= 7; i++) {
                        String tok = rows[r] + i;
                        tokens.add(tok);
                        defAlpha.add(tok);
                        aliases.put(tok, tok);
                        aliases.put(Tables.DIATONIC[i - 1] + octaves[r], tok);
                    }
                }
            }
            case "grid_2x7" -> {
                String[] rows = {"L", "H"};
                int[] octaves = {3, 4};
                for (int r = 0; r < rows.length; r++) {
                    for (int i = 1; i <= 7; i++) {
                        String tok = rows[r] + i;
                        tokens.add(tok);
                        defAlpha.add(tok);
                        aliases.put(tok, tok);
                        aliases.put(Tables.DIATONIC[i - 1] + octaves[r], tok);
                    }
                }
            }
            case "drum_djem_2x4" -> {
                for (int i = 1; i <= 8; i++) {
                    String tok = "D" + i;
                    tokens.add(tok);
                    defAlpha.add(tok);
                    aliases.put(tok, tok);
                }
            }
            case "drum_glorious" -> {
                tokens.add("DON");
                tokens.add("KA");
                defAlpha.add("DON");
                defAlpha.add("KA");
                aliases.put("DON", "DON");
                aliases.put("KA", "KA");
                aliases.put("D1", "DON");
                aliases.put("D2", "KA");
                aliases.put("LEFT", "DON");
                aliases.put("RIGHT", "KA");
            }
            case "grid_noteblock_3x8" -> {
                // Vanilla/EMI note-block semitones: -12 = F#3 (MIDI 54), 0 = F#4 (MIDI 66), +12 = F#5 (MIDI 78).
                for (int offset = MIN_GENSHIN_PITCH; offset <= MAX_GENSHIN_PITCH; offset++) {
                    int midi = 66 + offset;
                    String tok = midiToken(midi);
                    tokens.add(tok);
                    aliases.put(tok, tok);
                    aliases.put("N" + (offset - MIN_GENSHIN_PITCH), tok);
                    addFlatAlias(aliases, midi, tok);
                    // On-screen 3x8 grid covers -12..+11; default generator uses natural notes in that range.
                    if (offset <= 11 && tok.indexOf('#') < 0) {
                        defAlpha.add(tok);
                    }
                }
            }
            case "midi_chromatic" -> {
                for (int midi = 0; midi <= 127; midi++) {
                    String tok = midiToken(midi);
                    tokens.add(tok);
                    aliases.put(tok, tok);
                    aliases.put("MIDI_" + midi, tok);
                    addFlatAlias(aliases, midi, tok);
                }
                Collections.addAll(defAlpha, "C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5");
            }
            case "custom" -> Collections.addAll(defAlpha, "C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5");
            default -> throw new IllegalStateException("Unhandled NoteDomain: " + id);
        }
    }

    private static String midiToken(int midi) {
        int pc = midi % 12;
        int octave = (midi / 12) - 1;
        return Tables.PITCH_CLASSES[pc] + octave;
    }

    private static void addFlatAlias(Map<String, String> aliases, int midi, String canonical) {
        int pc = midi % 12;
        int octave = (midi / 12) - 1;
        String flat = switch (pc) {
            case 1 -> "DB" + octave;
            case 3 -> "EB" + octave;
            case 6 -> "GB" + octave;
            case 8 -> "AB" + octave;
            case 10 -> "BB" + octave;
            default -> null;
        };
        if (flat != null) aliases.put(flat, canonical);
    }

    public String id() {
        return id;
    }

    /** Finite canonical token list, or empty for {@link #CUSTOM}. */
    public List<String> canonicalTokens() {
        return canonicalTokens;
    }

    /** Default playable alphabet used by deterministic pattern generation. */
    public List<String> defaultGeneratorAlphabet() {
        return defaultAlphabet;
    }

    @Nullable
    public static NoteDomain parseLenient(@Nullable String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        NoteDomain direct = BY_ID.get(trimmed.toLowerCase(Locale.ROOT).replace('-', '_'));
        if (direct != null) return direct;
        return BY_ID.get(trimmed.toUpperCase(Locale.ROOT).replace('-', '_'));
    }

    /**
     * Exact hardware domain for a known Genshin Instruments, Even More Instruments,
     * or Immersive Melodies item id, or {@code null} for unknown third-party items.
     */
    @Nullable
    public static NoteDomain knownHardwareDomain(@Nullable String instrumentId) {
        if (instrumentId == null || instrumentId.isEmpty()) return null;
        if ("genshinstrument:nightwind_horn".equals(instrumentId)) return GRID_2X7;
        if ("genshinstrument:djem_djem_drum".equals(instrumentId)) return DRUM_DJEM_2X4;
        if ("genshinstrument:glorious_drum".equals(instrumentId)) return DRUM_GLORIOUS;
        if (GI_GRID_3X7.contains(instrumentId) || EMI_GRID_3X7.contains(instrumentId)) return GRID_3X7;
        if (instrumentId.startsWith("evenmoreinstruments:") && instrumentId.endsWith("_note_block_instrument")) {
            return GRID_NOTEBLOCK_3X8;
        }
        if (instrumentId.startsWith("immersive_melodies:")) return MIDI_CHROMATIC;
        return null;
    }

    /** Resolve the effective domain for an instrument and tier. */
    public static NoteDomain forInstrument(@Nullable String instrumentId, BuffTier tier) {
        NoteDomain known = knownHardwareDomain(instrumentId);
        if (known != null) return known;
        if (tier == BuffTier.MOBILE) return MIDI_CHROMATIC;
        if (instrumentId != null && (instrumentId.startsWith("genshinstrument:")
                || instrumentId.startsWith("evenmoreinstruments:"))) {
            return GRID_3X7;
        }
        return CUSTOM;
    }

    /**
     * Normalize a user-, JSON-, or backend-supplied note token into this domain's
     * canonical representation, or {@code null} if invalid for this domain.
     */
    @Nullable
    public String normalizeToken(@Nullable String raw) {
        if (raw == null) return null;
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (upper.isEmpty() || upper.length() > MAX_TOKEN_LENGTH) return null;
        if (this == CUSTOM) {
            String midiNorm = MIDI_CHROMATIC.aliasToCanonical.get(upper);
            if (midiNorm != null) return midiNorm;
            for (int i = 0; i < upper.length(); i++) {
                char c = upper.charAt(i);
                boolean ok = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                        || c == '_' || c == '#' || c == '-';
                if (!ok) return null;
            }
            return upper;
        }
        return aliasToCanonical.get(upper);
    }

    /** Normalize and deduplicate an explicit generator alphabet, returning {@code null} if any token is invalid. */
    @Nullable
    public List<String> normalizeAlphabet(@Nullable List<String> rawAlphabet) {
        if (rawAlphabet == null || rawAlphabet.isEmpty()) return defaultAlphabet;
        Set<String> out = new LinkedHashSet<>();
        for (String raw : rawAlphabet) {
            String norm = normalizeToken(raw);
            if (norm == null) return null;
            out.add(norm);
        }
        return out.isEmpty() ? null : List.copyOf(out);
    }

    /**
     * Convert a server-verified Genshin Instruments / Even More Instruments sound
     * payload into this domain's canonical note token, or {@code null} if any field
     * is out of bounds or inconsistent with the grid button identifier.
     *
     * @param soundIndex {@code NoteSound.index} or {@code HeldNoteSound.index()}
     * @param pitch      {@code NoteSoundMetadata.pitch()} ({@code -12..+12})
     * @param gridRow    {@code NoteGridButtonIdentifier.row}, or {@code -1} when absent
     * @param gridCol    {@code NoteGridButtonIdentifier.column}, or {@code -1} when absent
     */
    @Nullable
    public static String fromGenshinSound(NoteDomain domain, int soundIndex, int pitch, int gridRow, int gridCol) {
        if (domain == null || pitch < MIN_GENSHIN_PITCH || pitch > MAX_GENSHIN_PITCH) return null;
        boolean hasGridId = gridRow >= 0 || gridCol >= 0;
        if (hasGridId && (gridRow < 0 || gridCol < 0)) return null;
        return switch (domain) {
            case GRID_3X7 -> {
                if (soundIndex < 0 || soundIndex >= 21) yield null;
                if (hasGridId) {
                    if (gridRow >= 7 || gridCol >= 3) yield null;
                    int expected = gridRow + (2 - gridCol) * 7;
                    if (expected != soundIndex) yield null;
                }
                yield GRID_3X7.canonicalTokens.get(soundIndex);
            }
            case GRID_2X7 -> {
                if (soundIndex < 0 || soundIndex >= 14) yield null;
                if (hasGridId) {
                    if (gridRow >= 7 || gridCol >= 2) yield null;
                    int expected = gridRow + (1 - gridCol) * 7;
                    if (expected != soundIndex) yield null;
                }
                yield GRID_2X7.canonicalTokens.get(soundIndex);
            }
            case DRUM_DJEM_2X4 -> {
                if (hasGridId || soundIndex < 0 || soundIndex >= 8) yield null;
                yield DRUM_DJEM_2X4.canonicalTokens.get(soundIndex);
            }
            case DRUM_GLORIOUS -> {
                if (hasGridId || soundIndex < 0 || soundIndex >= 2) yield null;
                yield DRUM_GLORIOUS.canonicalTokens.get(soundIndex);
            }
            case GRID_NOTEBLOCK_3X8 -> {
                if (soundIndex != 0) yield null;
                if (hasGridId && (gridRow >= 8 || gridCol >= 3)) yield null;
                yield GRID_NOTEBLOCK_3X8.canonicalTokens.get(pitch - MIN_GENSHIN_PITCH);
            }
            default -> null;
        };
    }

    /** Convert a MIDI tone ({@code 0..127}) into canonical {@link #MIDI_CHROMATIC} notation, or {@code null}. */
    @Nullable
    public static String fromMidiTone(int tone) {
        if (tone < 0 || tone > 127) return null;
        return MIDI_CHROMATIC.canonicalTokens.get(tone);
    }
}

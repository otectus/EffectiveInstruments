package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.melody.ActivationPolicy;
import com.crims.effectiveinstruments.melody.HintVisibility;
import com.crims.effectiveinstruments.melody.InstrumentPatternConfig;
import com.crims.effectiveinstruments.melody.NoteDomain;
import com.crims.effectiveinstruments.melody.PatternGenerator;
import com.crims.effectiveinstruments.melody.PatternLatchScope;
import com.crims.effectiveinstruments.melody.PatternSpec;
import com.crims.effectiveinstruments.melody.UnverifiedBackendPolicy;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 1.7.0 / 1.8.0: layered, row-tolerant instrument -> aura mapping assembly, shared
 * by the stationary and mobile tiers. Pure (no registry or file access) so the
 * precedence, legacy rules, and 1.8.0 melodic pattern validations are unit-tested
 * directly.
 *
 * <p>Layers are applied lowest first: shipped/datapack documents (in
 * {@link com.crims.effectiveinstruments.data.AuraDataSources#collisionOrder()}),
 * then the optional config-directory override file, then the world's operator
 * edits. Each row replaces the instrument's entry from lower layers. A row that
 * fails validation is reported with its source, key and reason and the lower
 * layer's entry survives — one bad row never empties a mapping.
 */
public final class MappingAssembler {

    private static final int MAX_ALPHABET_TOKENS = 64;

    /** One published mapping entry with the layer that supplied it and optional 1.8.0 pattern config. */
    public record Entry(String defaultId, List<String> allowed, String source, InstrumentPatternConfig patternConfig) {
        public Entry(String defaultId, List<String> allowed, String source) {
            this(defaultId, allowed, source, InstrumentPatternConfig.NONE);
        }

        public Entry {
            allowed = List.copyOf(allowed);
            patternConfig = patternConfig == null ? InstrumentPatternConfig.NONE : patternConfig;
        }
    }

    /** One parsed row before validation. */
    public record Row(String instrument, String defaultId, List<String> allowed, boolean stringForm,
                      InstrumentPatternConfig patternConfig) {
        public Row(String instrument, String defaultId, List<String> allowed, boolean stringForm) {
            this(instrument, defaultId, allowed, stringForm, InstrumentPatternConfig.NONE);
        }

        public Row {
            allowed = List.copyOf(allowed);
            patternConfig = patternConfig == null ? InstrumentPatternConfig.NONE : patternConfig;
        }
    }

    /**
     * What the assembler may know about a preset id.
     *
     * @return {@code null} for an unknown id, otherwise whether it supports the tier
     */
    public interface PresetLookup {
        @Nullable
        Boolean supportsTier(String presetId);
    }

    /**
     * Legacy-file interpretation.
     *
     * @param expandOffensive     add the shipped counterpart of shipped positives (offensive migration pending)
     * @param canonicalPositive   instrument -> the pre-1.4.4 shared default that file version shipped;
     *                            non-empty only while the 1.4.4 unique-assignment migration is pending
     * @param counterpart         shipped positive -> offensive counterpart
     * @param isShippedPositive   recognises shipped positives
     */
    public record LegacyPolicy(boolean expandOffensive, Map<String, String> canonicalPositive,
                               Function<String, Optional<String>> counterpart,
                               Function<String, Boolean> isShippedPositive) {
        public static final LegacyPolicy NONE = new LegacyPolicy(false, Map.of(), id -> Optional.empty(), id -> false);

        boolean active() {
            return expandOffensive || !canonicalPositive.isEmpty();
        }
    }

    /** Problems (reported as errors) and notes (informational) collected during assembly. */
    public static final class Report {
        public final List<String> problems = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();
    }

    /**
     * Parse one mapping document into rows. A newer-than-supported or non-integer
     * {@code schemaVersion} rejects the whole document (reported).
     */
    public static List<Row> parse(@Nullable JsonObject root, String source, Report report) {
        List<Row> rows = new ArrayList<>();
        if (root == null) {
            report.problems.add(source + ": not a JSON object");
            return rows;
        }
        if (root.has(AuraSchema.FIELD)) {
            JsonElement v = root.get(AuraSchema.FIELD);
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) {
                report.problems.add(source + ": non-integer schemaVersion — file ignored");
                return rows;
            }
            int version = v.getAsInt();
            if (version > AuraSchema.MAPPING_SUPPORTED_VERSION) {
                report.problems.add(source + ": schemaVersion " + version + " is newer than supported ("
                        + AuraSchema.MAPPING_SUPPORTED_VERSION + ") — file ignored");
                return rows;
            }
        }
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            String rawKey = e.getKey();
            if (rawKey.startsWith("_") || AuraSchema.FIELD.equals(rawKey)) continue;
            String key = rawKey.indexOf(':') < 0 ? "minecraft:" + rawKey : rawKey;
            if (!isValidInstrumentKey(key)) {
                report.problems.add(source + ": '" + rawKey + "' is not a valid item id — row skipped");
                continue;
            }
            JsonElement value = e.getValue();
            if (value == null || value.isJsonNull()) continue;
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                String id = value.getAsString();
                if (id.isEmpty()) {
                    report.problems.add(source + ": '" + key + "' maps to an empty aura id — row skipped");
                    continue;
                }
                rows.add(new Row(key, id, List.of(id), true, InstrumentPatternConfig.NONE));
                continue;
            }
            if (!value.isJsonObject()) {
                report.problems.add(source + ": '" + key + "' must be an aura id or an object — row skipped");
                continue;
            }
            JsonObject obj = value.getAsJsonObject();
            if (!obj.has("default") || !obj.get("default").isJsonPrimitive()
                    || obj.get("default").getAsString().isEmpty()) {
                report.problems.add(source + ": '" + key + "' has no 'default' aura — row skipped");
                continue;
            }
            String def = obj.get("default").getAsString();
            Set<String> allowed = new LinkedHashSet<>();
            allowed.add(def);
            if (obj.has("allowed")) {
                if (!obj.get("allowed").isJsonArray()) {
                    report.problems.add(source + ": '" + key + "' 'allowed' must be an array — using the default only");
                } else {
                    for (JsonElement a : obj.getAsJsonArray("allowed")) {
                        if (a.isJsonPrimitive() && a.getAsJsonPrimitive().isString() && !a.getAsString().isEmpty()) {
                            allowed.add(a.getAsString());
                        }
                    }
                }
            }
            InstrumentPatternConfig patternCfg = parsePatternConfig(obj, source, key, report);
            if (patternCfg == null) {
                continue; // malformed pattern block reported; skip row so lower layer survives
            }
            rows.add(new Row(key, def, List.copyOf(allowed), false, patternCfg));
        }
        return rows;
    }

    @Nullable
    private static InstrumentPatternConfig parsePatternConfig(JsonObject obj, String source, String key, Report report) {
        ActivationPolicy policy = null;
        if (obj.has("activationPolicy") && !obj.get("activationPolicy").isJsonNull()) {
            if (!obj.get("activationPolicy").isJsonPrimitive() || !obj.get("activationPolicy").getAsJsonPrimitive().isString()) {
                report.problems.add(source + ": '" + key + "' activationPolicy must be a string — row skipped");
                return null;
            }
            policy = ActivationPolicy.parseLenient(obj.get("activationPolicy").getAsString());
            if (policy == null) {
                report.problems.add(source + ": '" + key + "' unknown activationPolicy '"
                        + obj.get("activationPolicy").getAsString() + "' — row skipped");
                return null;
            }
        }

        UnverifiedBackendPolicy fallback = null;
        if (obj.has("unverifiedFallback") && !obj.get("unverifiedFallback").isJsonNull()) {
            if (!obj.get("unverifiedFallback").isJsonPrimitive() || !obj.get("unverifiedFallback").getAsJsonPrimitive().isString()) {
                report.problems.add(source + ": '" + key + "' unverifiedFallback must be a string — row skipped");
                return null;
            }
            fallback = UnverifiedBackendPolicy.parseLenient(obj.get("unverifiedFallback").getAsString());
            if (fallback == null) {
                report.problems.add(source + ": '" + key + "' unknown unverifiedFallback '"
                        + obj.get("unverifiedFallback").getAsString() + "' — row skipped");
                return null;
            }
        }

        HintVisibility hints = null;
        if (obj.has("hintVisibility") && !obj.get("hintVisibility").isJsonNull()) {
            if (!obj.get("hintVisibility").isJsonPrimitive() || !obj.get("hintVisibility").getAsJsonPrimitive().isString()) {
                report.problems.add(source + ": '" + key + "' hintVisibility must be a string — row skipped");
                return null;
            }
            hints = HintVisibility.parseLenient(obj.get("hintVisibility").getAsString());
            if (hints == null) {
                report.problems.add(source + ": '" + key + "' unknown hintVisibility '"
                        + obj.get("hintVisibility").getAsString() + "' — row skipped");
                return null;
            }
        }

        PatternLatchScope latch = null;
        if (obj.has("latchScope") && !obj.get("latchScope").isJsonNull()) {
            if (!obj.get("latchScope").isJsonPrimitive() || !obj.get("latchScope").getAsJsonPrimitive().isString()) {
                report.problems.add(source + ": '" + key + "' latchScope must be a string — row skipped");
                return null;
            }
            latch = PatternLatchScope.parseLenient(obj.get("latchScope").getAsString());
            if (latch == null) {
                report.problems.add(source + ": '" + key + "' unknown latchScope '"
                        + obj.get("latchScope").getAsString() + "' — row skipped");
                return null;
            }
        }

        NoteDomain declaredDomain = null;
        if (obj.has("noteDomain") && !obj.get("noteDomain").isJsonNull()) {
            if (!obj.get("noteDomain").isJsonPrimitive() || !obj.get("noteDomain").getAsJsonPrimitive().isString()) {
                report.problems.add(source + ": '" + key + "' noteDomain must be a string — row skipped");
                return null;
            }
            declaredDomain = NoteDomain.parseLenient(obj.get("noteDomain").getAsString());
            if (declaredDomain == null) {
                report.problems.add(source + ": '" + key + "' unknown noteDomain '"
                        + obj.get("noteDomain").getAsString() + "' — row skipped");
                return null;
            }
        }

        Map<String, PatternSpec> patterns = new LinkedHashMap<>();
        if (obj.has("patterns") && !obj.get("patterns").isJsonNull()) {
            if (!obj.get("patterns").isJsonObject()) {
                report.problems.add(source + ": '" + key + "' 'patterns' must be an object — row skipped");
                return null;
            }
            JsonObject pObj = obj.getAsJsonObject("patterns");
            if (pObj.size() > PatternGenerator.MAX_PATTERNS_PER_INSTRUMENT) {
                report.problems.add(source + ": '" + key + "' defines more than "
                        + PatternGenerator.MAX_PATTERNS_PER_INSTRUMENT + " patterns — row skipped");
                return null;
            }
            for (Map.Entry<String, JsonElement> pe : pObj.entrySet()) {
                String auraId = pe.getKey();
                if (auraId.startsWith("_")) continue;
                PatternSpec spec = parsePatternSpec(pe.getValue(), source, key, auraId, report);
                if (spec == null) return null;
                patterns.put(auraId, spec);
            }
        }

        InstrumentPatternConfig.GeneratorRule autoGen = null;
        if (obj.has("generatePatterns") && !obj.get("generatePatterns").isJsonNull()) {
            autoGen = parseGeneratorRule(obj.get("generatePatterns"), source, key, report);
            if (autoGen == null) return null;
        }

        return new InstrumentPatternConfig(policy, fallback, hints, latch, declaredDomain, patterns, autoGen);
    }

    @Nullable
    private static PatternSpec parsePatternSpec(JsonElement el, String source, String key, String auraId, Report report) {
        if (el == null || el.isJsonNull()) {
            report.problems.add(source + ": '" + key + "' pattern for '" + auraId + "' is null — row skipped");
            return null;
        }
        if (el.isJsonArray()) {
            List<String> notes = parseStringList(el.getAsJsonArray(), PatternGenerator.MAX_LENGTH + 1);
            if (notes == null || notes.size() < PatternGenerator.MIN_LENGTH || notes.size() > PatternGenerator.MAX_LENGTH) {
                report.problems.add(source + ": '" + key + "' pattern for '" + auraId + "' must be an array of "
                        + PatternGenerator.MIN_LENGTH + ".." + PatternGenerator.MAX_LENGTH + " note strings — row skipped");
                return null;
            }
            return PatternSpec.fixed(notes);
        }
        if (!el.isJsonObject()) {
            report.problems.add(source + ": '" + key + "' pattern for '" + auraId
                    + "' must be a note array or object — row skipped");
            return null;
        }
        JsonObject o = el.getAsJsonObject();
        String modeRaw = o.has("mode") && o.get("mode").isJsonPrimitive()
                ? o.get("mode").getAsString().trim().toUpperCase(Locale.ROOT)
                : (o.has("notes") ? "FIXED" : "GENERATED");
        if ("FIXED".equals(modeRaw)) {
            if (!o.has("notes") || !o.get("notes").isJsonArray()) {
                report.problems.add(source + ": '" + key + "' FIXED pattern for '" + auraId
                        + "' requires a 'notes' array — row skipped");
                return null;
            }
            List<String> notes = parseStringList(o.getAsJsonArray("notes"), PatternGenerator.MAX_LENGTH + 1);
            if (notes == null || notes.size() < PatternGenerator.MIN_LENGTH || notes.size() > PatternGenerator.MAX_LENGTH) {
                report.problems.add(source + ": '" + key + "' FIXED pattern for '" + auraId + "' must contain "
                        + PatternGenerator.MIN_LENGTH + ".." + PatternGenerator.MAX_LENGTH + " notes — row skipped");
                return null;
            }
            return PatternSpec.fixed(notes);
        }
        if ("GENERATED".equals(modeRaw)) {
            int[] bounds = parseLengthBounds(o, source, key + " (" + auraId + ")", report);
            if (bounds == null) return null;
            List<String> alphabet = null;
            if (o.has("alphabet") && !o.get("alphabet").isJsonNull()) {
                if (!o.get("alphabet").isJsonArray()) {
                    report.problems.add(source + ": '" + key + "' alphabet for '" + auraId + "' must be an array — row skipped");
                    return null;
                }
                alphabet = parseStringList(o.getAsJsonArray("alphabet"), MAX_ALPHABET_TOKENS);
                if (alphabet == null || alphabet.isEmpty()) {
                    report.problems.add(source + ": '" + key + "' alphabet for '" + auraId
                            + "' must contain 1.." + MAX_ALPHABET_TOKENS + " note strings — row skipped");
                    return null;
                }
            }
            return PatternSpec.generated(bounds[0], bounds[1], alphabet);
        }
        report.problems.add(source + ": '" + key + "' unknown pattern mode '" + modeRaw
                + "' for '" + auraId + "' — row skipped");
        return null;
    }

    @Nullable
    private static InstrumentPatternConfig.GeneratorRule parseGeneratorRule(
            JsonElement el, String source, String key, Report report) {
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean()) {
            boolean enabled = el.getAsBoolean();
            return enabled
                    ? InstrumentPatternConfig.GeneratorRule.ofLength(PatternGenerator.DEFAULT_LENGTH)
                    : InstrumentPatternConfig.GeneratorRule.disabled();
        }
        if (!el.isJsonObject()) {
            report.problems.add(source + ": '" + key + "' 'generatePatterns' must be a boolean or object — row skipped");
            return null;
        }
        JsonObject o = el.getAsJsonObject();
        boolean enabled = !o.has("enabled") || (o.get("enabled").isJsonPrimitive() && o.get("enabled").getAsBoolean());
        if (!enabled) return InstrumentPatternConfig.GeneratorRule.disabled();
        int[] bounds = parseLengthBounds(o, source, key, report);
        if (bounds == null) return null;
        List<String> alphabet = null;
        if (o.has("alphabet") && !o.get("alphabet").isJsonNull()) {
            if (!o.get("alphabet").isJsonArray()) {
                report.problems.add(source + ": '" + key + "' generatePatterns.alphabet must be an array — row skipped");
                return null;
            }
            alphabet = parseStringList(o.getAsJsonArray("alphabet"), MAX_ALPHABET_TOKENS);
            if (alphabet == null || alphabet.isEmpty()) {
                report.problems.add(source + ": '" + key + "' generatePatterns.alphabet must contain 1.."
                        + MAX_ALPHABET_TOKENS + " note strings — row skipped");
                return null;
            }
        }
        return new InstrumentPatternConfig.GeneratorRule(true, bounds[0], bounds[1], alphabet);
    }

    @Nullable
    private static int[] parseLengthBounds(JsonObject o, String source, String label, Report report) {
        int min = PatternGenerator.DEFAULT_LENGTH;
        int max = PatternGenerator.DEFAULT_LENGTH;
        if (o.has("length")) {
            Integer len = asInt(o.get("length"));
            if (len == null) {
                report.problems.add(source + ": '" + label + "' length must be an integer — row skipped");
                return null;
            }
            min = len;
            max = len;
        }
        if (o.has("minLength")) {
            Integer v = asInt(o.get("minLength"));
            if (v == null) {
                report.problems.add(source + ": '" + label + "' minLength must be an integer — row skipped");
                return null;
            }
            min = v;
            if (!o.has("maxLength") && !o.has("length")) max = Math.max(min, max);
        }
        if (o.has("maxLength")) {
            Integer v = asInt(o.get("maxLength"));
            if (v == null) {
                report.problems.add(source + ": '" + label + "' maxLength must be an integer — row skipped");
                return null;
            }
            max = v;
            if (!o.has("minLength") && !o.has("length")) min = Math.min(min, max);
        }
        if (min < PatternGenerator.MIN_LENGTH || max > PatternGenerator.MAX_LENGTH || min > max) {
            report.problems.add(source + ": '" + label + "' pattern length bounds (" + min + ".." + max
                    + ") must satisfy " + PatternGenerator.MIN_LENGTH + " <= min <= max <= "
                    + PatternGenerator.MAX_LENGTH + " — row skipped");
            return null;
        }
        return new int[]{min, max};
    }

    @Nullable
    private static Integer asInt(JsonElement el) {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) return null;
        try {
            double d = el.getAsDouble();
            int i = (int) d;
            return d == i ? i : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static List<String> parseStringList(JsonArray arr, int maxAllowed) {
        if (arr.size() > maxAllowed) return null;
        List<String> out = new ArrayList<>(arr.size());
        for (JsonElement e : arr) {
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) return null;
            String s = e.getAsString().trim();
            if (s.isEmpty() || s.length() > NoteDomain.MAX_TOKEN_LENGTH) return null;
            out.add(s);
        }
        return out;
    }

    /**
     * Apply one layer's rows onto {@code acc} (default pattern validation seed {@code 1L}).
     *
     * @param tierName used in report lines ("stationary"/"mobile")
     */
    public static void apply(Map<String, Entry> acc, List<Row> rows, String source, LegacyPolicy legacy,
                             PresetLookup lookup, String tierName, Report report) {
        apply(acc, rows, source, legacy, lookup, tierName, 1L,
                ActivationPolicy.LEGACY_ACTIVITY, PatternGenerator.DEFAULT_LENGTH, report);
    }

    /**
     * Apply one layer's rows onto {@code acc}, validating any 1.8.0 pattern bindings
     * against the instrument's note domain and allowed auras before replacing a lower
     * layer's entry.
     */
    public static void apply(Map<String, Entry> acc, List<Row> rows, String source, LegacyPolicy legacy,
                             PresetLookup lookup, String tierName, long worldSeed,
                             ActivationPolicy defaultPolicy, int defaultGeneratedLength, Report report) {
        BuffTier tier = "mobile".equalsIgnoreCase(tierName) ? BuffTier.MOBILE : BuffTier.STATIONARY;
        for (Row row : rows) {
            Row r = row;
            if (legacy.active() && !r.patternConfig().hasOverrides()) {
                String legacyDefault = legacy.canonicalPositive().get(r.instrument());
                if (legacyDefault != null && legacyDefault.equals(r.defaultId())
                        && isLegacyAllowed(r, legacyDefault, legacy)) {
                    report.notes.add(source + ": '" + r.instrument() + "' still has the pre-1.4.4 shared default '"
                            + r.defaultId() + "' — treated as untouched; the lower layer's entry applies");
                    continue;
                }
                if (legacy.expandOffensive()) {
                    Set<String> expanded = new LinkedHashSet<>(r.allowed());
                    for (String id : r.allowed()) {
                        legacy.counterpart().apply(id).ifPresent(off -> {
                            if (lookup.supportsTier(off) != null) expanded.add(off);
                        });
                    }
                    if (expanded.size() != r.allowed().size()) {
                        report.notes.add(source + ": '" + r.instrument()
                                + "' predates offensive auras — added the shipped counterpart in memory");
                        r = new Row(r.instrument(), r.defaultId(), List.copyOf(expanded), r.stringForm(), r.patternConfig());
                    }
                }
            }
            Boolean defaultOk = lookup.supportsTier(r.defaultId());
            if (defaultOk == null) {
                report.problems.add(source + ": '" + r.instrument() + "' default aura '" + r.defaultId()
                        + "' does not exist — row skipped" + keptNote(acc, r.instrument()));
                continue;
            }
            if (!defaultOk) {
                report.problems.add(source + ": '" + r.instrument() + "' default aura '" + r.defaultId()
                        + "' does not support the " + tierName + " tier — row skipped" + keptNote(acc, r.instrument()));
                continue;
            }
            List<String> allowed = new ArrayList<>();
            for (String id : r.allowed()) {
                Boolean ok = lookup.supportsTier(id);
                if (ok == null) {
                    report.problems.add(source + ": '" + r.instrument() + "' lists unknown aura '" + id + "' — dropped");
                } else if (!ok) {
                    report.problems.add(source + ": '" + r.instrument() + "' lists '" + id
                            + "', which does not support the " + tierName + " tier — dropped");
                } else if (!allowed.contains(id)) {
                    allowed.add(id);
                }
            }

            // 1.8.0: validate noteDomain and pattern bindings before committing row.
            InstrumentPatternConfig pcfg = r.patternConfig();
            NoteDomain hardwareDomain = NoteDomain.knownHardwareDomain(r.instrument());
            if (pcfg.declaredDomain() != null && hardwareDomain != null && pcfg.declaredDomain() != hardwareDomain) {
                report.problems.add(source + ": '" + r.instrument() + "' declares noteDomain '"
                        + pcfg.declaredDomain().id() + "', incompatible with hardware domain '"
                        + hardwareDomain.id() + "' — row skipped" + keptNote(acc, r.instrument()));
                continue;
            }
            NoteDomain domain = pcfg.declaredDomain() != null
                    ? pcfg.declaredDomain()
                    : NoteDomain.forInstrument(r.instrument(), tier);
            ActivationPolicy effPolicy = pcfg.effectivePolicy(defaultPolicy);
            if (pcfg.hasOverrides() || effPolicy.requiresPattern()) {
                PatternGenerator.GenerationResult check = PatternGenerator.resolve(
                        worldSeed, tierName, r.instrument(), domain, allowed, pcfg, effPolicy, defaultGeneratedLength);
                if (check instanceof PatternGenerator.GenerationResult.Failure fail) {
                    report.problems.add(source + ": '" + r.instrument() + "' invalid melodic pattern config ("
                            + fail.reason() + ") — row skipped" + keptNote(acc, r.instrument()));
                    continue;
                }
            }

            Entry previous = acc.get(r.instrument());
            if (previous != null && !sameNamespaceLayer(previous.source(), source)) {
                report.notes.add("'" + r.instrument() + "': " + source + " overrides " + previous.source());
            }
            acc.put(r.instrument(), new Entry(r.defaultId(), List.copyOf(allowed), source, pcfg));
        }
    }

    /** Serialize a mapping row (including any 1.8.0 pattern fields) into canonical JSON. */
    public static JsonObject toJson(String defaultId, List<String> allowed, InstrumentPatternConfig patternConfig) {
        JsonObject row = new JsonObject();
        row.addProperty("default", defaultId);
        JsonArray arr = new JsonArray();
        for (String a : allowed) arr.add(a);
        row.add("allowed", arr);
        if (patternConfig != null && patternConfig.hasOverrides()) {
            if (patternConfig.activationPolicy() != null) {
                row.addProperty("activationPolicy", patternConfig.activationPolicy().name());
            }
            if (patternConfig.unverifiedFallback() != null) {
                row.addProperty("unverifiedFallback", patternConfig.unverifiedFallback().name());
            }
            if (patternConfig.hintVisibility() != null) {
                row.addProperty("hintVisibility", patternConfig.hintVisibility().name());
            }
            if (patternConfig.latchScope() != null) {
                row.addProperty("latchScope", patternConfig.latchScope().name());
            }
            if (patternConfig.declaredDomain() != null) {
                row.addProperty("noteDomain", patternConfig.declaredDomain().id());
            }
            if (!patternConfig.explicitPatterns().isEmpty()) {
                JsonObject pObj = new JsonObject();
                for (Map.Entry<String, PatternSpec> pe : patternConfig.explicitPatterns().entrySet()) {
                    PatternSpec sp = pe.getValue();
                    if (sp.mode() == PatternSpec.Mode.FIXED) {
                        JsonArray notes = new JsonArray();
                        for (String n : sp.fixedNotes()) notes.add(n);
                        pObj.add(pe.getKey(), notes);
                    } else {
                        JsonObject g = new JsonObject();
                        g.addProperty("mode", "GENERATED");
                        if (sp.minLength() == sp.maxLength()) {
                            g.addProperty("length", sp.minLength());
                        } else {
                            g.addProperty("minLength", sp.minLength());
                            g.addProperty("maxLength", sp.maxLength());
                        }
                        if (sp.customAlphabet() != null && !sp.customAlphabet().isEmpty()) {
                            JsonArray alpha = new JsonArray();
                            for (String n : sp.customAlphabet()) alpha.add(n);
                            g.add("alphabet", alpha);
                        }
                        pObj.add(pe.getKey(), g);
                    }
                }
                row.add("patterns", pObj);
            }
            if (patternConfig.autoGenerate() != null) {
                InstrumentPatternConfig.GeneratorRule rule = patternConfig.autoGenerate();
                if (!rule.enabled()) {
                    row.addProperty("generatePatterns", false);
                } else {
                    JsonObject g = new JsonObject();
                    if (rule.minLength() == rule.maxLength()) {
                        g.addProperty("length", rule.minLength());
                    } else {
                        g.addProperty("minLength", rule.minLength());
                        g.addProperty("maxLength", rule.maxLength());
                    }
                    if (rule.alphabet() != null && !rule.alphabet().isEmpty()) {
                        JsonArray alpha = new JsonArray();
                        for (String n : rule.alphabet()) alpha.add(n);
                        g.add("alphabet", alpha);
                    }
                    row.add("generatePatterns", g);
                }
            }
        }
        return row;
    }

    private static boolean isLegacyAllowed(Row r, String legacyDefault, LegacyPolicy legacy) {
        Optional<String> counterpart = legacy.counterpart().apply(legacyDefault);
        for (String id : r.allowed()) {
            if (id.equals(legacyDefault)) continue;
            if (counterpart.isPresent() && counterpart.get().equals(id)) continue;
            return false;
        }
        return true;
    }

    /** Convenience: ordered, immutable copy. */
    public static Map<String, Entry> freeze(Map<String, Entry> acc) {
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(acc));
    }

    private static String keptNote(Map<String, Entry> acc, String instrument) {
        Entry e = acc.get(instrument);
        return e == null ? "" : " (keeping '" + e.defaultId() + "' from " + e.source() + ")";
    }

    private static boolean sameNamespaceLayer(String a, String b) {
        return a.equals(b);
    }

    /** {@code namespace:path} with the vanilla resource-location character rules. */
    public static boolean isValidInstrumentKey(String key) {
        int colon = key.indexOf(':');
        if (colon <= 0 || colon == key.length() - 1 || key.indexOf(':', colon + 1) >= 0) return false;
        String ns = key.substring(0, colon);
        String path = key.substring(colon + 1);
        return ns.matches("[a-z0-9_.-]+") && path.matches("[a-z0-9_./-]+");
    }

    private MappingAssembler() {}
}

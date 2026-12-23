package com.crims.effectiveinstruments.aura;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 1.7.0: layered, row-tolerant instrument → aura mapping assembly, shared by the
 * stationary and mobile tiers. Pure (no registry or file access) so the precedence
 * and legacy rules are unit-tested directly.
 *
 * <p>Layers are applied lowest first: shipped/datapack documents (in
 * {@link com.crims.effectiveinstruments.data.AuraDataSources#collisionOrder()}),
 * then the optional config-directory override file, then the world's operator
 * edits. Each row replaces the instrument's entry from lower layers. A row that
 * fails validation is reported with its source, key and reason and the lower
 * layer's entry survives — one bad row never empties a mapping.
 *
 * <p>Legacy interpretation applies only to config files that predate the
 * matching migration (their marker file is absent): string-form or positive-only
 * rows gain the shipped offensive counterpart of a recognised shipped positive,
 * and a stationary row whose default is a shipped positive other than the
 * instrument's canonical one (a pre-1.4.4 shared default) defers to the lower
 * layer. Datapack rows and post-migration files are always taken as written, so a
 * pack author's explicit single-polarity mapping stays single-polarity.
 */
public final class MappingAssembler {

    /** One published mapping entry with the layer that supplied it. */
    public record Entry(String defaultId, List<String> allowed, String source) {}

    /** One parsed row before validation. */
    public record Row(String instrument, String defaultId, List<String> allowed, boolean stringForm) {}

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
     * @param canonicalPositive   instrument → the pre-1.4.4 shared default that file version shipped;
     *                            non-empty only while the 1.4.4 unique-assignment migration is pending
     * @param counterpart         shipped positive → offensive counterpart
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
            if (version > AuraSchema.MAPPING_VERSION) {
                report.problems.add(source + ": schemaVersion " + version + " is newer than supported ("
                        + AuraSchema.MAPPING_VERSION + ") — file ignored");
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
                rows.add(new Row(key, id, List.of(id), true));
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
            rows.add(new Row(key, def, List.copyOf(allowed), false));
        }
        return rows;
    }

    /**
     * Apply one layer's rows onto {@code acc}.
     *
     * @param tierName used in report lines ("stationary"/"mobile")
     */
    public static void apply(Map<String, Entry> acc, List<Row> rows, String source, LegacyPolicy legacy,
                             PresetLookup lookup, String tierName, Report report) {
        for (Row row : rows) {
            Row r = row;
            if (legacy.active()) {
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
                        r = new Row(r.instrument(), r.defaultId(), List.copyOf(expanded), r.stringForm());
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
            Entry previous = acc.get(r.instrument());
            if (previous != null && !sameNamespaceLayer(previous.source(), source)) {
                report.notes.add("'" + r.instrument() + "': " + source + " overrides " + previous.source());
            }
            acc.put(r.instrument(), new Entry(r.defaultId(), List.copyOf(allowed), source));
        }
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

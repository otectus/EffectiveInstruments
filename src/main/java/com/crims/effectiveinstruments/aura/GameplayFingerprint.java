package com.crims.effectiveinstruments.aura;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Normalized, order-insensitive description of the <em>gameplay</em> fields of an
 * aura preset JSON file. Used by the 1.7.0 in-memory replacement layer to tell an
 * untouched shipped default (eligible for automatic Iron's spell replacement)
 * from a modpack author's customization (kept as authored).
 *
 * <p>Compared fields: {@code polarity}, {@code tiers}, {@code durationTicks},
 * {@code radius}, {@code effects} (id + amplifier) and {@code action}. Every
 * omitted field is normalized to the value the loader would use, and numbers are
 * clamped to the ranges the loader enforces, so a file that only differs in field
 * order, explicit-vs-implicit defaults, or out-of-range values the loader clamps
 * anyway fingerprints identically.
 *
 * <p>Ignored (cosmetic or per-install state): {@code displayName},
 * {@code description}, {@code color}, {@code icon}, {@code iconSelected},
 * {@code sortOrder}, {@code enabled}, {@code showInSelector}, {@code provider},
 * {@code _provenance}, {@code schemaVersion}. {@code enabled} and
 * {@code showInSelector} carry over onto the replacement unchanged.
 *
 * <p>Pure Java (Gson only) — unit-testable without a Minecraft runtime.
 */
public final class GameplayFingerprint {

    /** Loader defaults mirrored here; see {@link AuraJsonLoader#parseFile}. */
    static final int DEFAULT_DURATION = 160;
    static final int MIN_DURATION = 20;
    static final int MAX_DURATION = 6000;
    static final int MIN_RADIUS = 1;
    static final int MAX_RADIUS = 64;
    static final int MAX_AMPLIFIER = 4;

    /** Fingerprint of a raw preset object. Never throws; malformed fields normalize to a marker. */
    public static String of(JsonObject root) {
        String polarity = normalizePolarity(root.get("polarity"));
        List<String> tiers = normalizeTiers(root.get("tiers"));
        int duration = normalizeDuration(root.get("durationTicks"));
        int radius = normalizeRadius(root.get("radius"));
        List<String> effects = normalizeEffects(root.get("effects"));
        String action = root.has("action") && root.get("action").isJsonObject()
                ? normalizeAction(root.getAsJsonObject("action"))
                : null;
        return canonical(polarity, tiers, duration, radius, effects, action);
    }

    /** Build the canonical string from already-normalized parts. */
    public static String canonical(String polarity, List<String> tiers, int duration, int radius,
                                   List<String> effects, @Nullable String action) {
        List<String> sortedTiers = new ArrayList<>(new TreeSet<>(tiers));
        List<String> sortedEffects = new ArrayList<>(effects);
        Collections.sort(sortedEffects);
        return "polarity=" + polarity
                + ";tiers=" + String.join(",", sortedTiers)
                + ";duration=" + duration
                + ";radius=" + radius
                + ";effects=" + String.join(",", sortedEffects)
                + ";action=" + (action == null ? "none" : action);
    }

    /**
     * Short stable digest of a canonical fingerprint, written into generated files as
     * {@code _provenance.gameplayFingerprint} so later releases can recognize an
     * untouched generated file even if the shipped table changes.
     */
    public static String digest(String canonical) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("sha256:");
            for (int i = 0; i < 12; i++) {
                sb.append(String.format(Locale.ROOT, "%02x", hash[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            // Every JRE ships SHA-256; fall back to the canonical string itself.
            return "raw:" + canonical;
        }
    }

    static String normalizePolarity(@Nullable JsonElement el) {
        if (el == null || !el.isJsonPrimitive()) return "positive";
        String raw = el.getAsString().trim().toLowerCase(Locale.ROOT);
        return switch (raw) {
            case "negative", "offensive", "debuff" -> "negative";
            default -> "positive";
        };
    }

    static List<String> normalizeTiers(@Nullable JsonElement el) {
        TreeSet<String> out = new TreeSet<>();
        if (el != null && el.isJsonArray()) {
            for (JsonElement t : el.getAsJsonArray()) {
                if (!t.isJsonPrimitive()) continue;
                String raw = t.getAsString().trim().toLowerCase(Locale.ROOT);
                if (raw.equals("stationary") || raw.equals("mobile")) out.add(raw);
            }
        }
        if (out.isEmpty()) out.add("stationary");
        return new ArrayList<>(out);
    }

    static int normalizeDuration(@Nullable JsonElement el) {
        Integer v = asInt(el);
        if (v == null) return el == null ? DEFAULT_DURATION : Integer.MIN_VALUE;
        return Math.max(MIN_DURATION, Math.min(MAX_DURATION, v));
    }

    static int normalizeRadius(@Nullable JsonElement el) {
        Integer v = asInt(el);
        if (v == null) return el == null ? -1 : Integer.MIN_VALUE;
        if (v < 0) return -1;
        return Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, v));
    }

    static List<String> normalizeEffects(@Nullable JsonElement el) {
        List<String> out = new ArrayList<>();
        if (el == null || !el.isJsonArray()) return out;
        for (JsonElement e : el.getAsJsonArray()) {
            if (!e.isJsonObject()) continue;
            JsonObject obj = e.getAsJsonObject();
            if (!obj.has("effect") || !obj.get("effect").isJsonPrimitive()) continue;
            String id = normalizeId(obj.get("effect").getAsString());
            if (id.isEmpty()) continue;
            Integer amp = obj.has("amplifier") ? asInt(obj.get("amplifier")) : Integer.valueOf(0);
            int a = amp == null ? -1 : Math.max(0, Math.min(MAX_AMPLIFIER, amp));
            out.add(id + "@" + a);
        }
        return out;
    }

    static String normalizeAction(JsonObject action) {
        String type = stringOr(action.get("type"), "?").toLowerCase(Locale.ROOT);
        String spell = normalizeId(stringOr(action.get("spell"), ""));
        Integer level = asInt(action.get("spellLevel"));
        String placement = stringOr(action.get("placement"), "").toUpperCase(Locale.ROOT);
        Integer interval = asInt(action.get("minimumIntervalTicks"));
        return type + "(" + spell + ",level=" + (level == null ? "default" : level)
                + ",placement=" + (placement.isEmpty() ? "default" : placement)
                + ",interval=" + (interval == null ? "default" : interval) + ")";
    }

    static String normalizeId(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return "";
        return s.indexOf(':') >= 0 ? s : "minecraft:" + s;
    }

    @Nullable
    private static Integer asInt(@Nullable JsonElement el) {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) return null;
        double d = el.getAsDouble();
        if (Double.isNaN(d) || Double.isInfinite(d) || d != Math.rint(d)) return null;
        if (d > Integer.MAX_VALUE || d < Integer.MIN_VALUE) return null;
        return (int) d;
    }

    private static String stringOr(@Nullable JsonElement el, String def) {
        return el != null && el.isJsonPrimitive() ? el.getAsString().trim() : def;
    }

    private GameplayFingerprint() {}
}

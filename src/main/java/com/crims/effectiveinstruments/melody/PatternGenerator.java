package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 1.8.0: deterministic, order-independent, prefix-free note sequence generator and
 * validator.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Same {@code (worldSeed, tierName, instrumentId, domain, specs)} always
 *       produces identical patterns across restarts, reloads, and JSON key
 *       reordering (generated aura ids are evaluated in canonical lexicographic
 *       order after locking fixed patterns).</li>
 *   <li>Every generated sequence uses only playable canonical tokens from the
 *       instrument's {@link NoteDomain} (or validated custom alphabet subset),
 *       has length in {@code [MIN_LENGTH, MAX_LENGTH]}, and is strictly duplicate-
 *       and prefix-free against all sibling patterns on the same instrument.</li>
 *   <li>Impossible constraints fail in bounded time ({@link #MAX_GENERATION_ATTEMPTS})
 *       with an explicit reason rather than looping indefinitely or silently
 *       lowering pattern length.</li>
 * </ul>
 */
public final class PatternGenerator {

    public static final int ALGORITHM_VERSION = 1;
    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 12;
    public static final int DEFAULT_LENGTH = 5;
    public static final int MAX_PATTERNS_PER_INSTRUMENT = 16;
    public static final int MAX_GENERATION_ATTEMPTS = 256;

    public sealed interface GenerationResult {
        record Ok(Map<String, List<String>> patterns, boolean usesGenerated) implements GenerationResult {}
        record Failure(String reason) implements GenerationResult {}
    }

    /**
     * Validate that a set of normalized sequences satisfies length bounds, count
     * bounds, domain membership, uniqueness, and strict prefix-freedom.
     *
     * @return empty if valid, or a human-readable problem description
     */
    public static Optional<String> validatePrefixFree(NoteDomain domain, Map<String, List<String>> patterns) {
        if (patterns.size() > MAX_PATTERNS_PER_INSTRUMENT) {
            return Optional.of("too many patterns (" + patterns.size() + " > " + MAX_PATTERNS_PER_INSTRUMENT + ")");
        }
        List<Map.Entry<String, List<String>>> entries = new ArrayList<>(patterns.entrySet());
        for (Map.Entry<String, List<String>> e : entries) {
            List<String> seq = e.getValue();
            if (seq == null || seq.size() < MIN_LENGTH || seq.size() > MAX_LENGTH) {
                return Optional.of("aura '" + e.getKey() + "' pattern length must be "
                        + MIN_LENGTH + ".." + MAX_LENGTH);
            }
            for (String tok : seq) {
                String norm = domain.normalizeToken(tok);
                if (norm == null || !norm.equals(tok)) {
                    return Optional.of("aura '" + e.getKey() + "' contains non-canonical note '" + tok
                            + "' for domain " + domain.id());
                }
            }
        }
        for (int i = 0; i < entries.size(); i++) {
            String auraA = entries.get(i).getKey();
            List<String> seqA = entries.get(i).getValue();
            for (int j = i + 1; j < entries.size(); j++) {
                String auraB = entries.get(j).getKey();
                List<String> seqB = entries.get(j).getValue();
                if (seqA.equals(seqB)) {
                    return Optional.of("duplicate pattern " + seqA + " shared by '" + auraA + "' and '" + auraB + "'");
                }
                if (isPrefix(seqA, seqB)) {
                    return Optional.of("ambiguous prefix: '" + auraA + "' pattern " + seqA
                            + " is a prefix of '" + auraB + "' pattern " + seqB);
                }
                if (isPrefix(seqB, seqA)) {
                    return Optional.of("ambiguous prefix: '" + auraB + "' pattern " + seqB
                            + " is a prefix of '" + auraA + "' pattern " + seqA);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Resolve fixed and/or generated patterns for an instrument's allowed auras.
     *
     * @param worldSeed              persisted server-owned pattern seed
     * @param tierName               {@code "stationary"} or {@code "mobile"}
     * @param instrumentId           canonical {@code namespace:path}
     * @param domain                 resolved note domain
     * @param allowedAuras           ordered allowed aura ids on this instrument
     * @param config                 parsed row pattern overrides
     * @param effectivePolicy        resolved activation policy
     * @param defaultGeneratedLength server config default generated length ({@code 2..12})
     */
    public static GenerationResult resolve(
            long worldSeed,
            String tierName,
            String instrumentId,
            NoteDomain domain,
            List<String> allowedAuras,
            InstrumentPatternConfig config,
            ActivationPolicy effectivePolicy,
            int defaultGeneratedLength
    ) {
        int clampedDefaultLen = Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, defaultGeneratedLength));
        Map<String, PatternSpec> explicit = config.explicitPatterns();

        // Reject explicit patterns targeting auras outside the instrument's allowed list.
        for (String key : explicit.keySet()) {
            if (!allowedAuras.contains(key)) {
                return new GenerationResult.Failure("pattern defined for aura '" + key
                        + "', which is not in '" + instrumentId + "' allowed auras " + allowedAuras);
            }
        }

        boolean autoGenConfigured = config.autoGenerate() != null
                ? config.autoGenerate().enabled()
                : (explicit.isEmpty() && effectivePolicy.requiresPattern());

        // Build full spec map for allowed auras.
        Map<String, PatternSpec> specs = new LinkedHashMap<>();
        for (String auraId : allowedAuras) {
            PatternSpec sp = explicit.get(auraId);
            if (sp != null) {
                specs.put(auraId, sp);
            } else if (autoGenConfigured) {
                InstrumentPatternConfig.GeneratorRule rule = config.autoGenerate();
                if (rule != null && rule.enabled()) {
                    specs.put(auraId, PatternSpec.generated(rule.minLength(), rule.maxLength(), rule.alphabet()));
                } else {
                    specs.put(auraId, PatternSpec.generated(clampedDefaultLen));
                }
            } else if (effectivePolicy.requiresPattern()) {
                return new GenerationResult.Failure("aura '" + auraId + "' is allowed on '" + instrumentId
                        + "' under " + effectivePolicy + " but has no pattern (define it in 'patterns' or enable 'generatePatterns')");
            }
        }

        if (specs.isEmpty()) {
            return new GenerationResult.Ok(Map.of(), false);
        }
        if (specs.size() > MAX_PATTERNS_PER_INSTRUMENT) {
            return new GenerationResult.Failure("instrument '" + instrumentId + "' requires "
                    + specs.size() + " patterns, exceeding limit " + MAX_PATTERNS_PER_INSTRUMENT);
        }

        // 1. Lock in and normalize all FIXED patterns first.
        Map<String, List<String>> placed = new LinkedHashMap<>();
        TreeMap<String, PatternSpec> generatedSpecs = new TreeMap<>();
        for (Map.Entry<String, PatternSpec> e : specs.entrySet()) {
            String auraId = e.getKey();
            PatternSpec sp = e.getValue();
            if (sp.mode() == PatternSpec.Mode.FIXED) {
                List<String> norm = new ArrayList<>(sp.fixedNotes().size());
                for (String raw : sp.fixedNotes()) {
                    String tok = domain.normalizeToken(raw);
                    if (tok == null) {
                        return new GenerationResult.Failure("aura '" + auraId + "' has invalid note '"
                                + raw + "' for domain " + domain.id());
                    }
                    norm.add(tok);
                }
                placed.put(auraId, Collections.unmodifiableList(norm));
            } else {
                generatedSpecs.put(auraId, sp);
            }
        }

        Optional<String> fixedErr = validatePrefixFree(domain, placed);
        if (fixedErr.isPresent()) {
            return new GenerationResult.Failure(fixedErr.get());
        }

        // 2. Deterministically generate remaining patterns in canonical auraId order.
        boolean usedGen = !generatedSpecs.isEmpty();
        for (Map.Entry<String, PatternSpec> e : generatedSpecs.entrySet()) {
            String auraId = e.getKey();
            PatternSpec sp = e.getValue();
            List<String> alphabet = domain.normalizeAlphabet(sp.customAlphabet());
            if (alphabet == null || alphabet.isEmpty()) {
                return new GenerationResult.Failure("aura '" + auraId
                        + "' has an empty or invalid custom alphabet for domain " + domain.id());
            }
            if (alphabet.size() == 1 && !placed.isEmpty()) {
                return new GenerationResult.Failure("impossible to generate prefix-free pattern for '"
                        + auraId + "' on '" + instrumentId + "' with 1-note alphabet " + alphabet);
            }

            List<String> chosen = generateOne(worldSeed, tierName, instrumentId, auraId,
                    alphabet, sp.minLength(), sp.maxLength(), placed);
            if (chosen == null) {
                return new GenerationResult.Failure("unable to generate conflict-free pattern for '"
                        + auraId + "' on '" + instrumentId + "' within " + MAX_GENERATION_ATTEMPTS
                        + " attempts (alphabet=" + alphabet.size() + ", length="
                        + sp.minLength() + ".." + sp.maxLength() + ", existing=" + placed.size() + ")");
            }
            placed.put(auraId, chosen);
        }

        // Preserve allowedAuras display order in the returned map.
        Map<String, List<String>> ordered = new LinkedHashMap<>();
        for (String auraId : allowedAuras) {
            List<String> seq = placed.get(auraId);
            if (seq != null) ordered.put(auraId, seq);
        }
        Optional<String> finalErr = validatePrefixFree(domain, ordered);
        if (finalErr.isPresent()) {
            return new GenerationResult.Failure(finalErr.get());
        }
        return new GenerationResult.Ok(Collections.unmodifiableMap(ordered), usedGen);
    }

    /**
     * Deterministic single-aura pattern helper for unmapped tagged instruments when
     * global {@link ActivationPolicy#SELECTED_PATTERN} is enabled.
     */
    public static List<String> generateSingle(long worldSeed, String tierName, String instrumentId,
                                              String auraId, NoteDomain domain, int length) {
        int len = Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, length));
        List<String> alphabet = domain.defaultGeneratorAlphabet();
        List<String> seq = generateOne(worldSeed, tierName, instrumentId, auraId, alphabet, len, len, Map.of());
        if (seq != null) return seq;
        // Fallback deterministic sequence when alphabet has >= 1 element and placed is empty.
        List<String> fallback = new ArrayList<>(len);
        for (int i = 0; i < len; i++) fallback.add(alphabet.get(i % alphabet.size()));
        return Collections.unmodifiableList(fallback);
    }

    @Nullable
    private static List<String> generateOne(
            long worldSeed,
            String tierName,
            String instrumentId,
            String auraId,
            List<String> alphabet,
            int minLen,
            int maxLen,
            Map<String, List<String>> placed
    ) {
        int alphaSize = alphabet.size();
        for (int attempt = 0; attempt < MAX_GENERATION_ATTEMPTS; attempt++) {
            byte[] digest = sha256("EI-MELODY-V" + ALGORITHM_VERSION
                    + "|" + Long.toHexString(worldSeed)
                    + "|" + tierName
                    + "|" + instrumentId
                    + "|" + auraId
                    + "|" + attempt);
            int span = maxLen - minLen + 1;
            int len = span <= 1 ? minLen : minLen + (uint16(digest, 0) % span);
            List<String> candidate = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                int byteOffset = 2 + (i * 2);
                int pick = uint16(digest, byteOffset) % alphaSize;
                candidate.add(alphabet.get(pick));
            }
            // Early attempts prefer musical motifs (at least 2 distinct notes and no 3-note drone)
            // when the alphabet has room; later attempts relax this so tight small alphabets still succeed.
            if (attempt < 64 && alphaSize >= 2 && !isVariedMotif(candidate, alphaSize)) {
                continue;
            }
            if (!conflictsWithAny(candidate, placed)) {
                return Collections.unmodifiableList(candidate);
            }
        }

        // Exhaustive deterministic fallback for small bounded search spaces (e.g. 2-note Glorious Drum)
        // so every mathematically solvable configuration succeeds without hash-collision luck.
        long space = boundedPower(alphaSize, minLen, 128L);
        if (space <= 64L) {
            int total = (int) space;
            byte[] seedDigest = sha256("EI-MELODY-EXH-V" + ALGORITHM_VERSION
                    + "|" + Long.toHexString(worldSeed) + "|" + tierName + "|" + instrumentId + "|" + auraId);
            int start = uint16(seedDigest, 0) % total;
            for (int offset = 0; offset < total; offset++) {
                int idx = (start + offset) % total;
                List<String> candidate = indexToSequence(idx, minLen, alphabet);
                if (!conflictsWithAny(candidate, placed)) {
                    return Collections.unmodifiableList(candidate);
                }
            }
        }
        return null;
    }

    private static List<String> indexToSequence(int index, int length, List<String> alphabet) {
        int base = alphabet.size();
        String[] out = new String[length];
        int rem = index;
        for (int i = length - 1; i >= 0; i--) {
            out[i] = alphabet.get(rem % base);
            rem /= base;
        }
        return List.of(out);
    }

    private static long boundedPower(int base, int exp, long cap) {
        long acc = 1L;
        for (int i = 0; i < exp; i++) {
            acc *= base;
            if (acc > cap) return cap;
        }
        return acc;
    }

    private static boolean isVariedMotif(List<String> seq, int alphaSize) {
        boolean hasDifferent = false;
        String first = seq.get(0);
        int run = 1;
        for (int i = 1; i < seq.size(); i++) {
            String cur = seq.get(i);
            if (!cur.equals(first)) hasDifferent = true;
            if (cur.equals(seq.get(i - 1))) {
                run++;
                if (alphaSize >= 3 && run >= 3) return false;
            } else {
                run = 1;
            }
        }
        return hasDifferent;
    }

    private static boolean conflictsWithAny(List<String> candidate, Map<String, List<String>> placed) {
        for (List<String> existing : placed.values()) {
            if (candidate.equals(existing) || isPrefix(candidate, existing) || isPrefix(existing, candidate)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isPrefix(List<String> shorter, List<String> longer) {
        if (shorter.size() > longer.size()) return false;
        for (int i = 0; i < shorter.size(); i++) {
            if (!shorter.get(i).equals(longer.get(i))) return false;
        }
        return true;
    }

    private static int uint16(byte[] bytes, int offset) {
        int b0 = bytes[offset % bytes.length] & 0xFF;
        int b1 = bytes[(offset + 1) % bytes.length] & 0xFF;
        return (b0 << 8) | b1;
    }

    private static byte[] sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private PatternGenerator() {}
}

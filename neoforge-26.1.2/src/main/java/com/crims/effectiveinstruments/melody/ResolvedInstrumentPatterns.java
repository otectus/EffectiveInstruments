package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.8.0: immutable server-resolved pattern table for one instrument in a published
 * {@code AuraRegistry} snapshot.
 *
 * @param instrumentId       canonical {@code namespace:path}
 * @param policy             effective activation policy
 * @param unverifiedFallback effective behavior on activity-only/unverified paths
 * @param hintVisibility     effective client hint policy
 * @param latchScope         session-wide vs single-invocation latch
 * @param domain             authoritative note domain
 * @param allPatterns        resolved sequences for every mapped allowed aura (for inspection/UI)
 * @param runnablePatterns   subset of {@code allPatterns} whose preset is currently enabled,
 *                           allowed, and runnable under the active spell provider
 * @param usesGenerated      true if at least one pattern came from deterministic generation
 */
public record ResolvedInstrumentPatterns(
        String instrumentId,
        ActivationPolicy policy,
        UnverifiedBackendPolicy unverifiedFallback,
        HintVisibility hintVisibility,
        PatternLatchScope latchScope,
        NoteDomain domain,
        Map<String, List<String>> allPatterns,
        Map<String, List<String>> runnablePatterns,
        boolean usesGenerated
) {
    public ResolvedInstrumentPatterns {
        Map<String, List<String>> copyAll = new LinkedHashMap<>();
        if (allPatterns != null) {
            for (Map.Entry<String, List<String>> e : allPatterns.entrySet()) {
                copyAll.put(e.getKey(), List.copyOf(e.getValue()));
            }
        }
        allPatterns = Collections.unmodifiableMap(copyAll);

        Map<String, List<String>> copyRun = new LinkedHashMap<>();
        if (runnablePatterns != null) {
            for (Map.Entry<String, List<String>> e : runnablePatterns.entrySet()) {
                copyRun.put(e.getKey(), List.copyOf(e.getValue()));
            }
        }
        runnablePatterns = Collections.unmodifiableMap(copyRun);
    }

    public boolean requiresPattern() {
        return policy.requiresPattern();
    }

    @Nullable
    public List<String> runnablePatternFor(@Nullable String auraId) {
        return auraId == null ? null : runnablePatterns.get(auraId);
    }

    @Nullable
    public List<String> anyPatternFor(@Nullable String auraId) {
        return auraId == null ? null : allPatterns.get(auraId);
    }

    public static ResolvedInstrumentPatterns legacy(String instrumentId, NoteDomain domain) {
        return new ResolvedInstrumentPatterns(
                instrumentId,
                ActivationPolicy.LEGACY_ACTIVITY,
                UnverifiedBackendPolicy.REQUIRE_MANUAL_VERIFIED,
                HintVisibility.FULL,
                PatternLatchScope.SESSION,
                domain,
                Map.of(),
                Map.of(),
                false
        );
    }
}

package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.8.0: optional melodic invocation overrides parsed from an instrument mapping row.
 *
 * <p>{@code null} policy fields inherit from {@code EIServerConfig.[melodicInvocation]}
 * at resolution time so untouched rows preserve exact 1.7.x behavior while still
 * honoring a server-wide opt-in when configured.
 */
public record InstrumentPatternConfig(
        @Nullable ActivationPolicy activationPolicy,
        @Nullable UnverifiedBackendPolicy unverifiedFallback,
        @Nullable HintVisibility hintVisibility,
        @Nullable PatternLatchScope latchScope,
        @Nullable NoteDomain declaredDomain,
        Map<String, PatternSpec> explicitPatterns,
        @Nullable GeneratorRule autoGenerate
) {
    /** Per-instrument {@code "generatePatterns"} block for allowed auras without an explicit entry. */
    public record GeneratorRule(boolean enabled, int minLength, int maxLength, @Nullable List<String> alphabet) {
        public GeneratorRule {
            alphabet = alphabet == null || alphabet.isEmpty() ? null : List.copyOf(alphabet);
            if (enabled && (minLength < PatternGenerator.MIN_LENGTH
                    || maxLength > PatternGenerator.MAX_LENGTH
                    || minLength > maxLength)) {
                throw new IllegalArgumentException("Invalid generatePatterns bounds: " + minLength + ".." + maxLength);
            }
        }

        public static GeneratorRule disabled() {
            return new GeneratorRule(false, PatternGenerator.DEFAULT_LENGTH, PatternGenerator.DEFAULT_LENGTH, null);
        }

        public static GeneratorRule ofLength(int length) {
            return new GeneratorRule(true, length, length, null);
        }
    }

    public static final InstrumentPatternConfig NONE = new InstrumentPatternConfig(
            null, null, null, null, null, Map.of(), null);

    public InstrumentPatternConfig {
        explicitPatterns = explicitPatterns == null || explicitPatterns.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(explicitPatterns));
    }

    /** True when the mapping row explicitly set any 1.8.0 melodic invocation field. */
    public boolean hasOverrides() {
        return activationPolicy != null
                || unverifiedFallback != null
                || hintVisibility != null
                || latchScope != null
                || declaredDomain != null
                || !explicitPatterns.isEmpty()
                || autoGenerate != null;
    }

    public ActivationPolicy effectivePolicy(ActivationPolicy serverDefault) {
        return activationPolicy != null ? activationPolicy : serverDefault;
    }

    public UnverifiedBackendPolicy effectiveUnverifiedFallback(UnverifiedBackendPolicy serverDefault) {
        return unverifiedFallback != null ? unverifiedFallback : serverDefault;
    }

    public HintVisibility effectiveHintVisibility(HintVisibility serverDefault) {
        return hintVisibility != null ? hintVisibility : serverDefault;
    }

    public PatternLatchScope effectiveLatchScope() {
        return latchScope != null ? latchScope : PatternLatchScope.SESSION;
    }
}

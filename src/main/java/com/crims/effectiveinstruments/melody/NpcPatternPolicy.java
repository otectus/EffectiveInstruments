package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 1.8.0: how NPC bard performers behave when holding an instrument whose effective
 * {@link ActivationPolicy} requires ordered note invocation.
 */
public enum NpcPatternPolicy {
    /**
     * Default: NPCs continue their existing automatic goal/cue/mobile performance
     * without being forced to solve a player note sequence.
     */
    LEGACY_AUTOMATIC,

    /**
     * NPCs holding a pattern-required instrument may only invoke its aura via a
     * verified authoritative NPC note emitter feeding the order matcher; synthetic
     * phrase cues do not bypass pattern matching.
     */
    REQUIRE_VERIFIED_EMITTER,

    /**
     * NPCs holding a pattern-required instrument stand down cleanly (no aura, no
     * synthetic cue audio, no wear).
     */
    QUIET_WHEN_REQUIRED;

    @Nullable
    public static NpcPatternPolicy parseLenient(@Nullable String raw) {
        if (raw == null) return null;
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (NpcPatternPolicy p : values()) {
            if (p.name().equals(norm)) return p;
        }
        return null;
    }
}

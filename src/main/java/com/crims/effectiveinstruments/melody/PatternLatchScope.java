package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 1.8.0: how long a completed note pattern authorizes aura/spell performance.
 */
public enum PatternLatchScope {
    /**
     * Default: completing the sequence authorizes the aura for the live instrument
     * session; subsequent valid notes/pulses keep the normal activity window alive
     * until the session closes, changes, or expires from inactivity.
     */
    SESSION,

    /**
     * Opt-in: each completed sequence authorizes one immediate legacy aura pulse
     * (or entry toward at most one committed musical spell cast, still subject to
     * warmup, mana, and cooldowns), after which the sequence must be played again.
     */
    PER_INVOCATION;

    @Nullable
    public static PatternLatchScope parseLenient(@Nullable String raw) {
        if (raw == null) return null;
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (PatternLatchScope s : values()) {
            if (s.name().equals(norm)) return s;
        }
        return null;
    }
}

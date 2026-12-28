package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 1.8.0: server operator behavior when an instrument requires a note pattern
 * ({@link ActivationPolicy#requiresPattern()}) on a performance path that cannot
 * provide {@link NoteIdentityCapability#NOTE_IDENTITY_VERIFIED} (for example,
 * client-driven Immersive Melodies autoplay or legacy count-only API calls).
 */
public enum UnverifiedBackendPolicy {
    /**
     * Secure default: withhold magical aura/spell activation when authoritative
     * note identity is unavailable; native instrument audio continues normally and
     * status surfaces report why activation is waiting for manual verified notes.
     */
    REQUIRE_MANUAL_VERIFIED,

    /**
     * Operator opt-in: allow {@link NoteIdentityCapability#ACTIVITY_ONLY} paths to
     * fall back to legacy activity activation using the player's resolved saved or
     * default selection (never switches auras on unverifiable tracks).
     */
    LEGACY_FALLBACK;

    @Nullable
    public static UnverifiedBackendPolicy parseLenient(@Nullable String raw) {
        if (raw == null) return null;
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (UnverifiedBackendPolicy p : values()) {
            if (p.name().equals(norm)) return p;
        }
        return null;
    }
}

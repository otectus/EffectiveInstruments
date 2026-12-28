package com.crims.effectiveinstruments.melody;

/**
 * 1.8.0: server-authoritative note verification capability for a backend and
 * performance path.
 */
public enum NoteIdentityCapability {
    /**
     * Server receives and validates an authoritative canonical note identity tied
     * to a genuine accepted instrument note on an active bound session.
     */
    NOTE_IDENTITY_VERIFIED,

    /**
     * Server can verify instrument playback activity (for example Immersive Melodies
     * {@code playing=true} autoplay or legacy activity-only API calls), but has no
     * authoritative per-note identity.
     */
    ACTIVITY_ONLY,

    /**
     * Backend, hook, or performance path is absent or inactive at runtime.
     */
    UNAVAILABLE;

    public boolean canVerifyOrder() {
        return this == NOTE_IDENTITY_VERIFIED;
    }
}

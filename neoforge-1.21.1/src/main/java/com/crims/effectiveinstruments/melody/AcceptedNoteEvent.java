package com.crims.effectiveinstruments.melody;

import com.crims.effectiveinstruments.aura.BuffTier;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * 1.8.0: normalized server-side note observation produced by an authoritative
 * instrument backend adapter or verified API caller.
 *
 * @param backendId     adapter identifier (e.g. {@code "gi-5.2-architectury"}, {@code "im-0.8.6-freeplay"}, {@code "api"})
 * @param instrumentId  canonical {@code namespace:path}
 * @param tier          {@code STATIONARY} or {@code MOBILE}
 * @param capability    verification level of this event
 * @param domain        note domain for {@code canonicalNote}
 * @param canonicalNote normalized note token when {@code capability == NOTE_IDENTITY_VERIFIED}, else {@code null}
 * @param release       true for held-note release / velocity-zero note-off
 * @param gameTime      monotonic server game clock tick
 */
public record AcceptedNoteEvent(
        String backendId,
        String instrumentId,
        BuffTier tier,
        NoteIdentityCapability capability,
        NoteDomain domain,
        @Nullable String canonicalNote,
        boolean release,
        long gameTime
) {
    public AcceptedNoteEvent {
        Objects.requireNonNull(backendId, "backendId");
        Objects.requireNonNull(instrumentId, "instrumentId");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(capability, "capability");
        Objects.requireNonNull(domain, "domain");
    }

    public boolean hasVerifiedIdentity() {
        return !release && capability == NoteIdentityCapability.NOTE_IDENTITY_VERIFIED && canonicalNote != null;
    }
}

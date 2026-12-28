package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 1.8.0: client hint visibility for configured instrument note patterns.
 *
 * <p>Note: {@link #FULL} transmits canonical note tokens in the synced catalog so
 * the selector and guide commands can display them. {@link #PROGRESS_ONLY} and
 * {@link #HIDDEN} omit note tokens from the synced catalog packet (transmitting
 * only pattern length or presence) to support memorization gameplay without
 * claiming cryptographic secrecy against server operators.
 */
public enum HintVisibility {
    /** Show full note sequence tokens and step-by-step progress in UI and guides. */
    FULL,
    /** Omit note tokens from client sync; show bounded step count/shape progress only. */
    PROGRESS_ONLY,
    /** Omit note tokens and partial step counts until a sequence completes. */
    HIDDEN;

    public boolean transmitsNoteTokens() {
        return this == FULL;
    }

    public boolean showsStepProgress() {
        return this != HIDDEN;
    }

    @Nullable
    public static HintVisibility parseLenient(@Nullable String raw) {
        if (raw == null) return null;
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (HintVisibility v : values()) {
            if (v.name().equals(norm)) return v;
        }
        return null;
    }
}

package com.crims.effectiveinstruments.melody;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * 1.8.0: per-instrument (or server-default) musical invocation policy.
 *
 * <p>Separate from preset actions (legacy effects vs native spells) and stored
 * player selection mode ({@code DEFAULT}, {@code OFF}, {@code EXPLICIT}).
 */
public enum ActivationPolicy {
    /**
     * 1.7.x behavior: sliding-window note activity or verified playback activates
     * the player's resolved aura. Default for all untouched worlds and mappings.
     */
    LEGACY_ACTIVITY,

    /**
     * Player selects an allowed aura (or instrument default) as usual, then plays
     * that aura's assigned ordered note sequence to authorize the performance.
     * {@code Off} remains practice mode.
     */
    SELECTED_PATTERN,

    /**
     * Playing an assigned ordered note sequence selects and authorizes the matching
     * allowed aura for the active session. Playing a different allowed aura's
     * sequence switches the active session aura without overwriting saved
     * default/explicit preferences. {@code Off} remains explicit practice mode.
     */
    PATTERN_SELECTS_AURA;

    public boolean requiresPattern() {
        return this != LEGACY_ACTIVITY;
    }

    @Nullable
    public static ActivationPolicy parseLenient(@Nullable String raw) {
        if (raw == null) return null;
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (ActivationPolicy p : values()) {
            if (p.name().equals(norm)) return p;
        }
        return null;
    }
}

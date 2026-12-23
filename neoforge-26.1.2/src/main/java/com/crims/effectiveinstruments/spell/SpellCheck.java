package com.crims.effectiveinstruments.spell;

import javax.annotation.Nullable;

/**
 * Result of validating a spell request against the live provider: registry
 * resolution (never the "none" fallback), reviewed adapter presence, the server's
 * enable switch, and the legal level range.
 *
 * @param availability  outcome
 * @param minLevel      legal minimum level (valid when the spell resolved)
 * @param maxLevel      legal maximum level (valid when the spell resolved)
 * @param support       adapter polarity: {@code true} support spell, {@code false} offensive,
 *                      {@code null} when no adapter resolved
 * @param placement     placement the adapter requires ({@code PERFORMER}/{@code PERFORMER_GROUND}),
 *                      {@code null} when no adapter resolved
 * @param detail        operator-facing detail (bounded)
 */
public record SpellCheck(SpellAvailability availability, int minLevel, int maxLevel,
                         @Nullable Boolean support, @Nullable String placement, @Nullable String detail) {
    public static SpellCheck of(SpellAvailability availability, String detail) {
        return new SpellCheck(availability, 1, 1, null, null, detail);
    }

    public int clampLevel(int requested) {
        return Math.max(minLevel, Math.min(maxLevel, requested));
    }
}

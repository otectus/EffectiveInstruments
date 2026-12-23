package com.crims.effectiveinstruments.spell;

import javax.annotation.Nullable;

/**
 * Outcome of one cast attempt plus bounded detail.
 *
 * @param outcome         structured outcome
 * @param reasonKey       translation key for the player-facing reason (may equal the outcome's)
 * @param retryAfterTicks hint for the scheduler's bounded retry (0 = scheduler default)
 * @param affected        admitted targets at commit (diagnostics only)
 * @param detail          operator-facing detail (bounded), or {@code null}
 */
public record CastResult(CastOutcome outcome, String reasonKey, int retryAfterTicks, int affected,
                         @Nullable String detail) {

    public static CastResult of(CastOutcome outcome) {
        return new CastResult(outcome, outcome.translationKey(), 0, 0, null);
    }

    public static CastResult of(CastOutcome outcome, String reasonKey, @Nullable String detail) {
        return new CastResult(outcome, reasonKey, 0, 0, detail);
    }

    public static CastResult cooldown(int remainingTicks) {
        return new CastResult(CastOutcome.COOLDOWN, CastOutcome.COOLDOWN.translationKey(),
                Math.max(1, remainingTicks), 0, null);
    }

    public static CastResult cast(int affected) {
        return new CastResult(CastOutcome.CAST, CastOutcome.CAST.translationKey(), 0, affected, null);
    }
}

package com.crims.effectiveinstruments.util;

/**
 * 1.7.0: the one implementation of "has {@code interval} ticks passed since
 * {@code last}?" (handoff §2.1).
 *
 * <p>"Never happened" is the explicit {@link #NEVER} value and is tested before any
 * subtraction, so no sentinel can overflow into "not yet due" (the 1.6.0 bug that
 * silently dropped the first mobile selection, blocked the first immediate aura
 * application and disabled the autoplay discovery scan). Time that moved backwards —
 * a second world loaded in the same JVM, {@code /time set} on a level clock — counts
 * as elapsed, so stale state can never lock a performer out.
 */
public final class GameClock {

    /** Marker for "never happened". */
    public static final long NEVER = Long.MIN_VALUE;

    /** True when {@code interval} ticks have passed since {@code last} (or it never happened). */
    public static boolean elapsed(long now, long last, long interval) {
        if (last == NEVER) return true;
        long delta = now - last;
        if (delta < 0) return true;
        return delta >= interval;
    }

    /** True when {@code last} happened and fewer than {@code interval} ticks passed. */
    public static boolean within(long now, long last, long interval) {
        return !elapsed(now, last, interval);
    }

    /** Ticks since {@code last}, or {@link Long#MAX_VALUE} when it never happened / time went backwards. */
    public static long since(long now, long last) {
        if (last == NEVER) return Long.MAX_VALUE;
        long delta = now - last;
        return delta < 0 ? Long.MAX_VALUE : delta;
    }

    private GameClock() {}
}

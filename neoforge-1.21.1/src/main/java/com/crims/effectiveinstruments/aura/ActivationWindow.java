package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.util.GameClock;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 1.7.0: the note-activity window that decides whether a performer is "playing"
 * (extracted from {@code PlayerAuraState} so the production logic is what the
 * tests exercise, handoff §7).
 *
 * <p>A performer is active while (a) the last note is at most {@code noteWindow}
 * ticks old and (b) at least {@code thresholdMin} notes fall inside the trailing
 * {@code thresholdWindow}. Every recorded note counts once — callers are
 * responsible for recording a held note's attack only.
 */
public final class ActivationWindow {

    private final Deque<Long> recent = new ArrayDeque<>();
    private long lastNote = GameClock.NEVER;
    /** Hard bound so a flood of notes cannot grow the deque without limit. */
    static final int MAX_TRACKED = 256;

    /** Record one played note at {@code now}. */
    public void record(long now, int thresholdWindow) {
        if (lastNote != GameClock.NEVER && now < lastNote) {
            // Clock moved backwards (another world, /time set): start over.
            recent.clear();
        }
        recent.addLast(now);
        lastNote = now;
        prune(now, thresholdWindow);
        while (recent.size() > MAX_TRACKED) recent.removeFirst();
    }

    /** Whether the performer counts as playing at {@code now}. */
    public boolean isActive(long now, int noteWindow, int thresholdWindow, int thresholdMin) {
        if (lastNote == GameClock.NEVER) return false;
        if (GameClock.elapsed(now, lastNote, noteWindow + 1L)) return false;
        prune(now, thresholdWindow);
        return recent.size() >= thresholdMin;
    }

    /** Notes inside the threshold window (status indicator progress). */
    public int notesInWindow(long now, int thresholdWindow) {
        prune(now, thresholdWindow);
        return recent.size();
    }

    public long lastNote() {
        return lastNote;
    }

    /** Forget all activity (instrument changed, session closed). */
    public void reset() {
        recent.clear();
        lastNote = GameClock.NEVER;
    }

    private void prune(long now, int thresholdWindow) {
        long start = now - thresholdWindow;
        while (!recent.isEmpty() && (recent.peekFirst() < start || recent.peekFirst() > now)) {
            recent.removeFirst();
        }
    }
}

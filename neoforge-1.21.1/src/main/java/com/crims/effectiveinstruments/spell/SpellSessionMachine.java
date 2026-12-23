package com.crims.effectiveinstruments.spell;

import javax.annotation.Nullable;

/**
 * Pure per-performer performance state machine:
 * {@code IDLE → WARMING → READY → CASTING_COMMIT → COOLDOWN}, with explicit
 * {@code SUSPENDED} and {@code UNAVAILABLE} states.
 *
 * <p>Invariants the scheduler relies on (and the unit tests pin):
 * <ul>
 *   <li>Activity is recorded at most once per game tick — chords, held notes and
 *       several note events in one tick are one eligibility update.</li>
 *   <li>The first cast of a session requires continuous activity for the whole
 *       warmup; silence cancels a pending cast.</li>
 *   <li>At most one commit per {@link #tick}; after a lag spike nothing is replayed
 *       — the next cast is scheduled from the actual commit tick.</li>
 *   <li>Cooldown readiness is an <em>input</em> ({@code readyAt}) owned by the
 *       persistent ledger, so reopening, swapping, reconnecting or reloading cannot
 *       reset it.</li>
 *   <li>Denied attempts (no target, no mana, cancelled, deferred) retry on a bounded
 *       interval instead of every tick.</li>
 * </ul>
 */
public final class SpellSessionMachine {

    public enum State { IDLE, WARMING, READY, CASTING_COMMIT, COOLDOWN, SUSPENDED, UNAVAILABLE }

    /** What the scheduler must do after a {@link #tick}. */
    public enum Decision {
        /** Nothing this tick. */
        NONE,
        /** Attempt exactly one native cast now and report it with {@link #onResult}. */
        COMMIT,
        /** The performance just went silent — end the session's fields. */
        SILENCED
    }

    /**
     * Inputs evaluated each tick.
     *
     * @param active      music is currently active (note window / verified playback)
     * @param warmupTicks required warmup for the first cast
     * @param readyAt     earliest tick a commit may happen (EI interval, spell cooldown, native cooldown)
     * @param blocked     non-null availability reason when the action cannot run at all
     * @param suspended   a higher-precedence tier suppresses this session
     * @param budget      the per-level commit budget still has room this tick
     */
    public record Inputs(boolean active, int warmupTicks, long readyAt, @Nullable String blocked,
                         boolean suspended, boolean budget) {}

    /** Default bounded retry for denied attempts. */
    public static final int DEFAULT_RETRY_TICKS = 20;

    private State state = State.IDLE;
    private long lastActivityTick = Long.MIN_VALUE;
    private long warmupStartTick = Long.MIN_VALUE;
    private long nextRetryTick = Long.MIN_VALUE;
    private long lastCommitTick = Long.MIN_VALUE;
    private int activityUpdates = 0;
    private boolean warmedUp = false;
    @Nullable
    private CastOutcome lastOutcome;
    @Nullable
    private String lastReasonKey;
    @Nullable
    private String blockedReason;

    /**
     * Record playing activity. Returns {@code true} when this was a new eligibility
     * update (first activity of this tick).
     */
    public boolean onActivity(long now) {
        if (now == lastActivityTick) return false;
        lastActivityTick = now;
        activityUpdates++;
        return true;
    }

    public Decision tick(long now, Inputs in) {
        if (in.blocked() != null) {
            blockedReason = in.blocked();
            if (state != State.UNAVAILABLE) state = State.UNAVAILABLE;
            warmedUp = false;
            return Decision.NONE;
        }
        blockedReason = null;
        if (state == State.UNAVAILABLE) state = State.IDLE;

        if (in.suspended()) {
            boolean wasPlaying = state != State.IDLE && state != State.SUSPENDED;
            state = State.SUSPENDED;
            warmedUp = false;
            return wasPlaying ? Decision.SILENCED : Decision.NONE;
        }
        if (state == State.SUSPENDED) state = State.IDLE;

        if (!in.active()) {
            boolean wasPlaying = state != State.IDLE;
            state = State.IDLE;
            warmedUp = false;
            warmupStartTick = Long.MIN_VALUE;
            return wasPlaying ? Decision.SILENCED : Decision.NONE;
        }

        switch (state) {
            case IDLE -> {
                state = State.WARMING;
                warmupStartTick = now;
                if (in.warmupTicks() <= 0) {
                    warmedUp = true;
                    state = State.READY;
                }
            }
            case WARMING -> {
                if (now - warmupStartTick >= in.warmupTicks()) {
                    warmedUp = true;
                    state = State.READY;
                }
            }
            case COOLDOWN -> {
                if (now >= in.readyAt()) state = State.READY;
            }
            default -> { }
        }

        if (state == State.READY) {
            if (now < in.readyAt()) {
                state = State.COOLDOWN;
                return Decision.NONE;
            }
            if (nextRetryTick != Long.MIN_VALUE && now < nextRetryTick) return Decision.NONE;
            if (!in.budget()) return Decision.NONE;
            state = State.CASTING_COMMIT;
            return Decision.COMMIT;
        }
        return Decision.NONE;
    }

    /** Report the result of a {@link Decision#COMMIT}. */
    public void onResult(long now, CastResult result) {
        lastOutcome = result.outcome();
        lastReasonKey = result.reasonKey();
        int retry = result.retryAfterTicks() > 0 ? result.retryAfterTicks() : DEFAULT_RETRY_TICKS;
        switch (result.outcome()) {
            case CAST -> {
                lastCommitTick = now;
                nextRetryTick = Long.MIN_VALUE;
                state = State.COOLDOWN;
            }
            case COOLDOWN -> {
                nextRetryTick = Long.MIN_VALUE;
                state = State.COOLDOWN;
            }
            case NO_TARGET, INSUFFICIENT_MANA, CANCELLED, DENIED, DEFERRED -> {
                nextRetryTick = now + retry;
                state = State.READY;
            }
            case UNAVAILABLE -> {
                nextRetryTick = now + retry;
                state = State.UNAVAILABLE;
            }
            case FAULT -> {
                lastCommitTick = now;
                state = State.IDLE;
                warmedUp = false;
            }
        }
    }

    /** Hard stop (close, break, death, ...). Cooldowns live in the ledger and are unaffected. */
    public void reset() {
        state = State.IDLE;
        warmedUp = false;
        warmupStartTick = Long.MIN_VALUE;
        nextRetryTick = Long.MIN_VALUE;
    }

    public State state() { return state; }
    public long lastActivityTick() { return lastActivityTick; }
    public long lastCommitTick() { return lastCommitTick; }
    public long warmupStartTick() { return warmupStartTick; }
    public int activityUpdates() { return activityUpdates; }
    public boolean warmedUp() { return warmedUp; }
    @Nullable public CastOutcome lastOutcome() { return lastOutcome; }
    @Nullable public String lastReasonKey() { return lastReasonKey; }
    @Nullable public String blockedReason() { return blockedReason; }
}

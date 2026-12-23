package com.crims.effectiveinstruments.performer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression coverage for {@code PlayInstrumentGoal}'s cooldown gate and note
 * cadence. The production class extends vanilla {@code Goal} and needs a live
 * {@code Mob}, so — as with the other state-machine tests in this module — the
 * scheduling rules are mirrored here rather than driven through Minecraft.
 *
 * <p><b>The bug this pins down.</b> 1.6.0 measured the cooldown with the goal's
 * own {@code stateTicks} counter, which is only advanced from {@code tick()}.
 * Vanilla's {@code GoalSelector} calls {@code tick()} <em>only while the goal is
 * running</em>, and {@code stop()} both entered COOLDOWN and reset
 * {@code stateTicks} to 0. So once a performance ended the counter froze at 0,
 * {@code coolDownElapsed()} was permanently false, and {@code canUse()} never
 * returned true again: every Tier-1 NPC (all nine adapter mods inherit this
 * goal) performed exactly once per world load and then stayed silent forever.
 * Cooldown is now a world-time deadline stamped in {@code stop()}.
 */
class PlayInstrumentGoalLifecycleTest {

    /** Mirrors the goal's cooldown bookkeeping across a full run → stop → re-run cycle. */
    private static final class GoalModel {
        boolean inCooldown;
        long cooldownUntilGameTime = Long.MIN_VALUE;
        final int cooldownTicks;

        GoalModel(int cooldownTicks) { this.cooldownTicks = cooldownTicks; }

        /** Mirror of {@code stop()}. */
        void stop(long gameTime) {
            inCooldown = true;
            cooldownUntilGameTime = gameTime + Math.max(1, cooldownTicks);
        }

        /** Mirror of {@code coolDownElapsed()}. */
        boolean coolDownElapsed(long gameTime) {
            if (!inCooldown) return true;
            return gameTime >= cooldownUntilGameTime;
        }
    }

    /** The 1.6.0 implementation, preserved so the deadlock stays demonstrable. */
    private static final class LegacyGoalModel {
        boolean inCooldown;
        int stateTicks;
        final int cooldownTicks;

        LegacyGoalModel(int cooldownTicks) { this.cooldownTicks = cooldownTicks; }

        void stop() { inCooldown = true; stateTicks = 0; }

        boolean coolDownElapsed() {
            return !inCooldown || stateTicks > cooldownTicks;
        }
    }

    @Test
    void legacyCooldownDeadlocksBecauseTickNeverRunsAfterStop() {
        LegacyGoalModel goal = new LegacyGoalModel(60);
        goal.stop();

        // No tick() calls happen while the goal is not running, so stateTicks
        // stays 0 no matter how much world time passes.
        assertFalse(goal.coolDownElapsed(), "legacy gate is stuck immediately after stop()");
        assertEquals(0, goal.stateTicks, "a stopped goal never ticks, so its counter cannot advance");
        assertFalse(goal.coolDownElapsed(), "legacy gate stays stuck forever — the NPC never plays again");
    }

    @Test
    void cooldownExpiresOnWorldTimeAndTheGoalBecomesUsableAgain() {
        GoalModel goal = new GoalModel(60);
        long stoppedAt = 1_000L;
        goal.stop(stoppedAt);

        assertFalse(goal.coolDownElapsed(stoppedAt), "still cooling down at the instant of stop");
        assertFalse(goal.coolDownElapsed(stoppedAt + 59), "one tick short of the window");
        assertTrue(goal.coolDownElapsed(stoppedAt + 60), "exactly cooldownTicks later is usable");
        assertTrue(goal.coolDownElapsed(stoppedAt + 5_000), "long past the window is usable");
    }

    @Test
    void freshGoalIsUsableBeforeItHasEverRun() {
        GoalModel goal = new GoalModel(60);
        assertTrue(goal.coolDownElapsed(0L), "a goal that never ran has no cooldown to serve");
    }

    @Test
    void zeroCooldownStillAdvancesAtLeastOneTick() {
        // Math.max(1, cooldownTicks) keeps a misconfigured 0 from letting the
        // goal restart on the very same tick it stopped, which would spin the
        // start/stop cycle every tick.
        GoalModel goal = new GoalModel(0);
        goal.stop(500L);
        assertFalse(goal.coolDownElapsed(500L));
        assertTrue(goal.coolDownElapsed(501L));
    }

    /** Mirror of the {@code handlePlaying} note gate: {@code (stateTicks - 1) % interval == 0}. */
    private static boolean emitsNote(int stateTicks, int noteIntervalTicks) {
        return (stateTicks - 1) % Math.max(1, noteIntervalTicks) == 0;
    }

    @Test
    void notesFireOnACadenceRatherThanEveryTick() {
        // stateTicks is 1-based on entry to the switch, so the first playing
        // tick must produce a note (no silent lead-in).
        assertTrue(emitsNote(1, 10), "first playing tick emits a note");
        for (int t = 2; t <= 10; t++) {
            assertFalse(emitsNote(t, 10), "tick " + t + " must stay silent");
        }
        assertTrue(emitsNote(11, 10), "next note lands one interval later");

        // Over a 200-tick (10s) performance: 20 notes at the default cadence,
        // not the 200 the pre-fix code charged durability for.
        int notes = 0;
        for (int t = 1; t <= 200; t++) if (emitsNote(t, 10)) notes++;
        assertEquals(20, notes);
    }

    @Test
    void noteIntervalOfOnePreservesEveryTickBehaviourForAdaptersThatWantIt() {
        for (int t = 1; t <= 5; t++) {
            assertTrue(emitsNote(t, 1), "interval 1 emits on every tick");
        }
        // Guard against a misconfigured 0 causing a division-by-zero.
        assertTrue(emitsNote(3, 0), "interval 0 is clamped to 1, not a crash");
    }
}

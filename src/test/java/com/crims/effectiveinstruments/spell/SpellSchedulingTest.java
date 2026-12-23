package com.crims.effectiveinstruments.spell;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Scheduling invariants on the production {@link SpellSessionMachine} and
 * {@link CooldownBook}: chords collapse to one eligibility update, warmup is
 * required, at most one commit per tick, nothing is replayed after a lag spike,
 * silence cancels a pending cast, and cooldowns survive reopen/swap/relog/reload
 * because they live in the ledger, not the session.
 */
class SpellSchedulingTest {

    private static final int WARMUP = 20;
    private static final int INTERVAL = 100;
    private static final int COOLDOWN = 500;

    private static SpellSessionMachine.Inputs active(long readyAt) {
        return new SpellSessionMachine.Inputs(true, WARMUP, readyAt, null, false, true);
    }

    @Test
    void manyNotesInOneTickAreOneEligibilityUpdate() {
        SpellSessionMachine m = new SpellSessionMachine();
        assertTrue(m.onActivity(100));
        for (int i = 0; i < 50; i++) assertFalse(m.onActivity(100), "chord note " + i);
        assertEquals(1, m.activityUpdates());
        assertTrue(m.onActivity(101));
        assertEquals(2, m.activityUpdates());
    }

    @Test
    void warmupIsRequiredBeforeTheFirstCommit() {
        SpellSessionMachine m = new SpellSessionMachine();
        int commits = 0;
        for (long t = 0; t < WARMUP; t++) {
            if (m.tick(t, active(Long.MIN_VALUE)) == SpellSessionMachine.Decision.COMMIT) commits++;
        }
        assertEquals(0, commits, "no commit during warmup");
        assertEquals(SpellSessionMachine.State.WARMING, m.state());
        assertEquals(SpellSessionMachine.Decision.COMMIT, m.tick(WARMUP, active(Long.MIN_VALUE)));
    }

    @Test
    void atMostOneCommitAndCooldownFromTheActualCommitTick() {
        CooldownBook book = new CooldownBook();
        UUID p = UUID.randomUUID();
        SpellSessionMachine m = new SpellSessionMachine();
        String spell = "irons_spellbooks:healing_circle";
        int commits = 0;
        for (long t = 0; t < 2000; t++) {
            m.onActivity(t);
            if (m.tick(t, active(book.readyAt(p, spell))) == SpellSessionMachine.Decision.COMMIT) {
                commits++;
                book.commit(p, spell, t, INTERVAL, COOLDOWN);
                m.onResult(t, CastResult.cast(1));
            }
        }
        // First commit at t=20, then every 500 ticks: 20, 520, 1020, 1520.
        assertEquals(4, commits);
    }

    @Test
    void noReplayAfterALagSpike() {
        CooldownBook book = new CooldownBook();
        UUID p = UUID.randomUUID();
        String spell = "s";
        SpellSessionMachine m = new SpellSessionMachine();
        m.onActivity(0);
        for (long t = 0; t <= WARMUP; t++) {
            if (m.tick(t, active(book.readyAt(p, spell))) == SpellSessionMachine.Decision.COMMIT) {
                book.commit(p, spell, t, INTERVAL, COOLDOWN);
                m.onResult(t, CastResult.cast(1));
            }
        }
        // Server stalls; the next tick arrives 5000 ticks later — enough for ten cooldowns.
        long late = 5020;
        m.onActivity(late);
        int commits = 0;
        if (m.tick(late, active(book.readyAt(p, spell))) == SpellSessionMachine.Decision.COMMIT) {
            commits++;
            book.commit(p, spell, late, INTERVAL, COOLDOWN);
            m.onResult(late, CastResult.cast(1));
        }
        m.onActivity(late + 1);
        if (m.tick(late + 1, active(book.readyAt(p, spell))) == SpellSessionMachine.Decision.COMMIT) commits++;
        assertEquals(1, commits, "one commit, never a burst of missed casts");
        assertEquals(late + COOLDOWN, book.readyAt(p, spell));
    }

    @Test
    void silenceCancelsAPendingCast() {
        SpellSessionMachine m = new SpellSessionMachine();
        m.tick(0, active(Long.MIN_VALUE));
        m.tick(10, active(Long.MIN_VALUE));
        assertEquals(SpellSessionMachine.Decision.SILENCED,
                m.tick(11, new SpellSessionMachine.Inputs(false, WARMUP, Long.MIN_VALUE, null, false, true)));
        assertEquals(SpellSessionMachine.State.IDLE, m.state());
        // Music resumes: warmup restarts from scratch.
        assertEquals(SpellSessionMachine.Decision.NONE, m.tick(12, active(Long.MIN_VALUE)));
        assertEquals(SpellSessionMachine.State.WARMING, m.state());
        assertEquals(SpellSessionMachine.Decision.NONE, m.tick(12 + WARMUP - 1, active(Long.MIN_VALUE)));
        assertEquals(SpellSessionMachine.Decision.COMMIT, m.tick(12 + WARMUP, active(Long.MIN_VALUE)));
    }

    @Test
    void reopenSwapRelogAndReloadCannotResetACooldown() {
        CooldownBook book = new CooldownBook();
        UUID p = UUID.randomUUID();
        String spell = "irons_spellbooks:fortify";
        book.commit(p, spell, 1000, INTERVAL, 3600);
        // Any of those transitions discards the session (new machine) but the ledger stays.
        SpellSessionMachine fresh = new SpellSessionMachine();
        for (long t = 1001; t < 1001 + 3000; t++) {
            assertNotEquals(SpellSessionMachine.Decision.COMMIT, fresh.tick(t, active(book.readyAt(p, spell))), "t=" + t);
        }
        assertEquals(SpellSessionMachine.State.COOLDOWN, fresh.state());
    }

    @Test
    void aliasesShareTheSpellCooldownButNotOtherSpells() {
        CooldownBook book = new CooldownBook();
        UUID p = UUID.randomUUID();
        // Two instruments mapped to Healing Circle share one key: the spell id.
        book.commit(p, "irons_spellbooks:healing_circle", 0, INTERVAL, COOLDOWN);
        assertEquals(COOLDOWN, book.readyAt(p, "irons_spellbooks:healing_circle"));
        // A different spell is still bound by the performer-wide minimum interval.
        assertEquals(INTERVAL, book.readyAt(p, "irons_spellbooks:cleanse"));
        // Another performer is unaffected.
        assertEquals(Long.MIN_VALUE, book.readyAt(UUID.randomUUID(), "irons_spellbooks:healing_circle"));
    }

    @Test
    void locksAreNeverShortened() {
        CooldownBook book = new CooldownBook();
        UUID p = UUID.randomUUID();
        book.commit(p, "s", 0, INTERVAL, 1000);
        book.commit(p, "s", 10, INTERVAL, 5);
        assertEquals(1000, book.spellReadyAt(p, "s"));
    }

    @Test
    void nativeAuthorityLeavesOnlyTheIntervalInTheLedger() {
        CooldownBook book = new CooldownBook();
        UUID p = UUID.randomUUID();
        book.commit(p, "s", 50, INTERVAL, 0);
        assertEquals(Long.MIN_VALUE, book.spellReadyAt(p, "s"));
        assertEquals(50 + INTERVAL, book.readyAt(p, "s"));
    }

    @Test
    void pruneDropsOnlyExpiredEntries() {
        CooldownBook book = new CooldownBook();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        book.commit(a, "s", 0, 10, 10);
        book.commit(b, "s", 10_000, 10, 10);
        assertTrue(book.prune(5_000));
        assertEquals(Long.MIN_VALUE, book.readyAt(a, "s"));
        assertEquals(10_010, book.readyAt(b, "s"));
    }

    @Test
    void deniedAttemptsRetryOnABoundedInterval() {
        SpellSessionMachine m = new SpellSessionMachine();
        m.tick(0, active(Long.MIN_VALUE));
        assertEquals(SpellSessionMachine.Decision.COMMIT, m.tick(WARMUP, active(Long.MIN_VALUE)));
        m.onResult(WARMUP, CastResult.of(CastOutcome.NO_TARGET));
        int attempts = 0;
        for (long t = WARMUP + 1; t <= WARMUP + 100; t++) {
            if (m.tick(t, active(Long.MIN_VALUE)) == SpellSessionMachine.Decision.COMMIT) {
                attempts++;
                m.onResult(t, CastResult.of(CastOutcome.NO_TARGET));
            }
        }
        assertEquals(5, attempts, "one retry per " + SpellSessionMachine.DEFAULT_RETRY_TICKS + " ticks, not every tick");
    }

    @Test
    void perLevelBudgetDefersWithoutLosingTheCast() {
        SpellSessionMachine m = new SpellSessionMachine();
        m.tick(0, active(Long.MIN_VALUE));
        SpellSessionMachine.Inputs noBudget = new SpellSessionMachine.Inputs(true, WARMUP, Long.MIN_VALUE, null, false, false);
        assertEquals(SpellSessionMachine.Decision.NONE, m.tick(WARMUP, noBudget));
        assertEquals(SpellSessionMachine.State.READY, m.state());
        assertEquals(SpellSessionMachine.Decision.COMMIT, m.tick(WARMUP + 1, active(Long.MIN_VALUE)));
    }

    @Test
    void unavailableAndSuspendedNeverCommit() {
        SpellSessionMachine m = new SpellSessionMachine();
        for (long t = 0; t < 200; t++) {
            assertEquals(SpellSessionMachine.Decision.NONE, m.tick(t,
                    new SpellSessionMachine.Inputs(true, WARMUP, Long.MIN_VALUE, "disabled", false, true)));
        }
        assertEquals(SpellSessionMachine.State.UNAVAILABLE, m.state());
        SpellSessionMachine s = new SpellSessionMachine();
        for (long t = 0; t < 200; t++) {
            assertNotEquals(SpellSessionMachine.Decision.COMMIT, s.tick(t,
                    new SpellSessionMachine.Inputs(true, WARMUP, Long.MIN_VALUE, null, true, true)));
        }
    }

    @Test
    void faultKeepsTheReservationAndIdlesTheSession() {
        SpellSessionMachine m = new SpellSessionMachine();
        m.tick(0, active(Long.MIN_VALUE));
        m.tick(WARMUP, active(Long.MIN_VALUE));
        m.onResult(WARMUP, CastResult.of(CastOutcome.FAULT));
        assertEquals(SpellSessionMachine.State.IDLE, m.state());
        assertTrue(CastOutcome.FAULT.committed(), "a faulted cast keeps its cooldown reservation");
        assertFalse(CastOutcome.CANCELLED.committed(), "a cancelled cast never consumes the reservation");
        assertFalse(CastOutcome.INSUFFICIENT_MANA.committed());
    }
}

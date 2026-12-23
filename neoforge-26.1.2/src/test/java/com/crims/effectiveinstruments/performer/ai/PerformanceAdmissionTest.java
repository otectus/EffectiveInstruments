package com.crims.effectiveinstruments.performer.ai;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Handoff §5.4: default caps 4 per chunk, 8 per owner, 256 per server; release; movement; fairness. */
class PerformanceAdmissionTest {

    private static final PerformanceAdmission.Caps DEFAULTS = new PerformanceAdmission.Caps(4, 8, 256);

    private static UUID id(int n) {
        return new UUID(0, n);
    }

    private static PerformanceAdmission.Slot slot(long chunk, UUID owner) {
        return new PerformanceAdmission.Slot("minecraft:overworld", chunk, owner);
    }

    @Test
    void atMostFourPerChunk() {
        PerformanceAdmission.Book b = new PerformanceAdmission.Book();
        for (int i = 0; i < 4; i++) assertTrue(b.tryAdmit(id(i), slot(1, null), DEFAULTS, 0));
        assertFalse(b.tryAdmit(id(9), slot(1, null), DEFAULTS, 0));
        assertTrue(b.tryAdmit(id(10), slot(2, null), DEFAULTS, 0), "another chunk has room");
    }

    @Test
    void atMostEightPerOwner() {
        PerformanceAdmission.Book b = new PerformanceAdmission.Book();
        UUID owner = id(1000);
        for (int i = 0; i < 8; i++) assertTrue(b.tryAdmit(id(i), slot(i, owner), DEFAULTS, 0));
        assertFalse(b.tryAdmit(id(50), slot(100, owner), DEFAULTS, 0));
        assertTrue(b.tryAdmit(id(51), slot(101, null), DEFAULTS, 0), "ownerless performers are not owner-capped");
    }

    @Test
    void serverCapApplies() {
        PerformanceAdmission.Book b = new PerformanceAdmission.Book();
        PerformanceAdmission.Caps small = new PerformanceAdmission.Caps(4, 8, 3);
        for (int i = 0; i < 3; i++) assertTrue(b.tryAdmit(id(i), slot(i, null), small, 0));
        assertFalse(b.tryAdmit(id(3), slot(3, null), small, 0));
    }

    @Test
    void releaseFreesCapacity() {
        PerformanceAdmission.Book b = new PerformanceAdmission.Book();
        for (int i = 0; i < 4; i++) b.tryAdmit(id(i), slot(1, null), DEFAULTS, 0);
        b.release(id(0));
        assertTrue(b.tryAdmit(id(5), slot(1, null), DEFAULTS, 1));
    }

    @Test
    void movingIntoAFullChunkLosesTheSlot() {
        PerformanceAdmission.Book b = new PerformanceAdmission.Book();
        for (int i = 0; i < 4; i++) b.tryAdmit(id(i), slot(1, null), DEFAULTS, 0);
        b.tryAdmit(id(9), slot(2, null), DEFAULTS, 0);
        assertFalse(b.refresh(id(9), slot(1, null), DEFAULTS, 5));
        assertFalse(b.isAdmitted(id(9)));
        assertTrue(b.refresh(id(0), slot(3, null), DEFAULTS, 5), "moving to an empty chunk keeps it");
    }

    @Test
    void theLongestWaitingPerformerGetsTheFreedSlot() {
        PerformanceAdmission.Book b = new PerformanceAdmission.Book();
        for (int i = 0; i < 4; i++) b.tryAdmit(id(i), slot(1, null), DEFAULTS, 0);
        assertFalse(b.tryAdmit(id(20), slot(1, null), DEFAULTS, 10)); // waits first
        assertFalse(b.tryAdmit(id(21), slot(1, null), DEFAULTS, 20));
        b.release(id(0));
        assertFalse(b.tryAdmit(id(21), slot(1, null), DEFAULTS, 30), "newer waiter yields");
        assertTrue(b.tryAdmit(id(20), slot(1, null), DEFAULTS, 31));
    }

    @Test
    void staleWaitersDoNotBlockForever() {
        PerformanceAdmission.Book b = new PerformanceAdmission.Book();
        for (int i = 0; i < 4; i++) b.tryAdmit(id(i), slot(1, null), DEFAULTS, 0);
        assertFalse(b.tryAdmit(id(20), slot(1, null), DEFAULTS, 10));
        b.release(id(0));
        assertTrue(b.tryAdmit(id(21), slot(1, null), DEFAULTS, 10 + PerformanceAdmission.Book.WAIT_FRESH_TICKS + 1));
    }
}

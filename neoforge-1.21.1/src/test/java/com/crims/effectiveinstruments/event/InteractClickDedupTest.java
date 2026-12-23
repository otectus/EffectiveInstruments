package com.crims.effectiveinstruments.event;

import net.minecraft.world.InteractionHand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Regression checks for 1-tick {@code EntityInteractSpecific} -> {@code EntityInteract}
 * deduplication (XM-002).
 */
class InteractClickDedupTest {

    @AfterEach
    void tearDown() {
        InteractClickDedup.clear();
    }

    @Test
    void deduplicatesSameTickAndNextTickEchoOnce() {
        UUID player = UUID.randomUUID();
        InteractClickDedup.record(player, 42, InteractionHand.MAIN_HAND, 100L, true);

        assertEquals(Boolean.TRUE,
                InteractClickDedup.consumeIfRecent(player, 42, InteractionHand.MAIN_HAND, 100L));
        // Consumed once; a second lookup does not re-trigger.
        assertNull(InteractClickDedup.consumeIfRecent(player, 42, InteractionHand.MAIN_HAND, 100L));

        InteractClickDedup.record(player, 42, InteractionHand.MAIN_HAND, 200L, false);
        assertEquals(Boolean.FALSE,
                InteractClickDedup.consumeIfRecent(player, 42, InteractionHand.MAIN_HAND, 201L));
    }

    @Test
    void expiresAfterWindowAndIsolatesEntityHandAndPlayer() {
        UUID player = UUID.randomUUID();
        UUID otherPlayer = UUID.randomUUID();

        InteractClickDedup.record(player, 7, InteractionHand.MAIN_HAND, 100L, true);
        assertNull(InteractClickDedup.consumeIfRecent(otherPlayer, 7, InteractionHand.MAIN_HAND, 100L));
        assertNull(InteractClickDedup.consumeIfRecent(player, 8, InteractionHand.MAIN_HAND, 100L));
        assertNull(InteractClickDedup.consumeIfRecent(player, 7, InteractionHand.OFF_HAND, 100L));
        // Still intact for the real matching tuple within 1 tick.
        assertEquals(Boolean.TRUE,
                InteractClickDedup.consumeIfRecent(player, 7, InteractionHand.MAIN_HAND, 101L));

        InteractClickDedup.record(player, 7, InteractionHand.MAIN_HAND, 300L, true);
        assertNull(InteractClickDedup.consumeIfRecent(player, 7, InteractionHand.MAIN_HAND, 302L));
    }

    @Test
    void forgetAndClearDropEntries() {
        UUID player = UUID.randomUUID();
        InteractClickDedup.record(player, 99, InteractionHand.MAIN_HAND, 500L, true);
        InteractClickDedup.forget(player);
        assertNull(InteractClickDedup.consumeIfRecent(player, 99, InteractionHand.MAIN_HAND, 500L));
    }
}

package com.crims.effectiveinstruments.event;

import net.minecraft.world.InteractionHand;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1-tick deduplication tracker bridging {@code PlayerInteractEvent.EntityInteractSpecific}
 * and {@code PlayerInteractEvent.EntityInteract} on NeoForge (XM-002).
 *
 * <p>MCA Reborn 7.8.x handles right-clicks and Shift+right-clicks inside
 * {@code VillagerEntityMCA#interactAt} (returning {@code InteractionResult.SUCCESS}), which
 * prevents {@code EntityInteract} from firing on MCA villagers. Listening on
 * {@code EntityInteractSpecific} restores MCA compatibility; recording the decision here
 * ensures the follow-up {@code EntityInteract} half of the same click on vanilla/non-MCA
 * mobs repeats the cancellation result without double-toggling companion state.
 */
public final class InteractClickDedup {

    static final long WINDOW_TICKS = 1L;

    private record Record(int entityId, InteractionHand hand, long gameTime, boolean consumed) {
    }

    private static final Map<UUID, Record> RECENT = new ConcurrentHashMap<>();

    private InteractClickDedup() {
    }

    /** Records the outcome decided during {@code EntityInteractSpecific} for this click. */
    public static void record(UUID playerId, int entityId, InteractionHand hand, long gameTime, boolean consumed) {
        if (playerId == null || hand == null) return;
        RECENT.put(playerId, new Record(entityId, hand, gameTime, consumed));
    }

    /**
     * Checks whether {@code EntityInteractSpecific} already decided this exact
     * {@code (playerId, entityId, hand)} click within {@value #WINDOW_TICKS} tick.
     *
     * @return {@code Boolean.TRUE} if the precise half consumed the click (caller should mirror
     *         cancellation without re-running side effects), {@code Boolean.FALSE} if the precise
     *         half inspected and passed on the click (caller should skip), or {@code null} if no
     *         recent matching precise click was recorded.
     */
    @Nullable
    public static Boolean consumeIfRecent(UUID playerId, int entityId, InteractionHand hand, long gameTime) {
        if (playerId == null || hand == null) return null;
        Record rec = RECENT.get(playerId);
        if (rec == null || rec.entityId() != entityId || rec.hand() != hand) {
            return null;
        }
        long elapsed = gameTime - rec.gameTime();
        RECENT.remove(playerId, rec);
        if (elapsed < 0 || elapsed > WINDOW_TICKS) {
            return null;
        }
        return rec.consumed();
    }

    /** Drops a player's dedup record on logout. */
    public static void forget(UUID playerId) {
        if (playerId != null) RECENT.remove(playerId);
    }

    /** Drops all dedup records on server stop. */
    public static void clear() {
        RECENT.clear();
    }
}

package com.crims.effectiveinstruments.performer.ai;

import com.crims.effectiveinstruments.config.EIServerConfig;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 1.7.0: capacity gate for simultaneous NPC performances (handoff §5.4) —
 * {@code npcs.maxPerformersPerChunk} (default 4), {@code maxPerformersPerOwner}
 * (8) and {@code maxPerformersPerServer} (256).
 *
 * <p>A performer must be admitted before its performance starts and keeps its slot
 * until it stops; every exit path (stop, death, removal, unload, dimension change,
 * server stop) releases it. Movement is accounted for: {@link #refresh} moves the
 * slot to the performer's current chunk and fails when that chunk is full.
 *
 * <p>Fairness: a performer that was refused is remembered as waiting (for a short
 * freshness window). When a slot frees up in a scope (chunk, owner or server), the
 * longest-waiting fresh contender for that scope gets it first, so a busy area
 * cannot starve one performer while others cycle through.
 *
 * <p>Server thread only. The decision core is pure ({@link Book}) for tests.
 */
public final class PerformanceAdmission {

    /** Where a performer is and who owns it. {@code owner} may be null (ownerless). */
    public record Slot(String dimension, long chunk, @Nullable UUID owner) {}

    /** Caps in force. */
    public record Caps(int perChunk, int perOwner, int perServer) {
        static Caps fromConfig() {
            return new Caps(EIServerConfig.safe(EIServerConfig.NPCS_MAX_PERFORMERS_PER_CHUNK, 4),
                    EIServerConfig.safe(EIServerConfig.NPCS_MAX_PERFORMERS_PER_OWNER, 8),
                    EIServerConfig.safe(EIServerConfig.NPCS_MAX_PERFORMERS_PER_SERVER, 256));
        }
    }

    /** Pure admission book. */
    public static final class Book {
        private final Map<UUID, Slot> admitted = new HashMap<>();
        private final Map<UUID, Waiter> waiting = new HashMap<>();

        private record Waiter(Slot slot, long since, long lastSeen) {}

        /** Freshness of a waiting entry, in ticks. */
        static final long WAIT_FRESH_TICKS = 200;

        public boolean tryAdmit(UUID id, Slot slot, Caps caps, long now) {
            if (admitted.containsKey(id)) return refresh(id, slot, caps, now);
            pruneWaiters(now);
            if (hasRoom(id, slot, caps, now)) {
                admitted.put(id, slot);
                waiting.remove(id);
                return true;
            }
            Waiter w = waiting.get(id);
            waiting.put(id, new Waiter(slot, w == null ? now : w.since(), now));
            return false;
        }

        /** Re-place an admitted performer at its current slot; false (and released) when that is over a cap. */
        public boolean refresh(UUID id, Slot slot, Caps caps, long now) {
            Slot current = admitted.get(id);
            if (current == null) return tryAdmit(id, slot, caps, now);
            if (current.equals(slot)) return true;
            admitted.remove(id);
            if (countChunk(slot, null) < caps.perChunk() && countOwner(slot.owner(), null) < caps.perOwner()) {
                admitted.put(id, slot);
                return true;
            }
            return false;
        }

        public void release(UUID id) {
            admitted.remove(id);
            waiting.remove(id);
        }

        public boolean isAdmitted(UUID id) {
            return admitted.containsKey(id);
        }

        public int admittedCount() {
            return admitted.size();
        }

        public void clear() {
            admitted.clear();
            waiting.clear();
        }

        private boolean hasRoom(UUID id, Slot slot, Caps caps, long now) {
            int chunk = countChunk(slot, null);
            int owner = countOwner(slot.owner(), null);
            int server = admitted.size();
            if (chunk >= caps.perChunk() || owner >= caps.perOwner() || server >= caps.perServer()) return false;
            long mySince = waiting.containsKey(id) ? waiting.get(id).since() : now;
            // Older fresh waiters competing for the same scope have precedence.
            int olderChunk = 0, olderOwner = 0, olderServer = 0;
            for (Map.Entry<UUID, Waiter> e : waiting.entrySet()) {
                if (e.getKey().equals(id)) continue;
                Waiter w = e.getValue();
                if (w.since() > mySince || (w.since() == mySince && e.getKey().compareTo(id) > 0)) continue;
                olderServer++;
                if (sameChunk(w.slot(), slot)) olderChunk++;
                if (slot.owner() != null && Objects.equals(w.slot().owner(), slot.owner())) olderOwner++;
            }
            return chunk + olderChunk < caps.perChunk()
                    && owner + olderOwner < caps.perOwner()
                    && server + olderServer < caps.perServer();
        }

        private void pruneWaiters(long now) {
            for (Iterator<Map.Entry<UUID, Waiter>> it = waiting.entrySet().iterator(); it.hasNext(); ) {
                Waiter w = it.next().getValue();
                if (now - w.lastSeen() > WAIT_FRESH_TICKS || now < w.lastSeen()) it.remove();
            }
        }

        private int countChunk(Slot slot, @Nullable UUID except) {
            int n = 0;
            for (Map.Entry<UUID, Slot> e : admitted.entrySet()) {
                if (e.getKey().equals(except)) continue;
                if (sameChunk(e.getValue(), slot)) n++;
            }
            return n;
        }

        private int countOwner(@Nullable UUID owner, @Nullable UUID except) {
            if (owner == null) return 0;
            int n = 0;
            for (Map.Entry<UUID, Slot> e : admitted.entrySet()) {
                if (e.getKey().equals(except)) continue;
                if (owner.equals(e.getValue().owner())) n++;
            }
            return n;
        }

        private static boolean sameChunk(Slot a, Slot b) {
            return a.chunk() == b.chunk() && a.dimension().equals(b.dimension());
        }
    }

    private static final Book BOOK = new Book();

    public static boolean tryAdmit(UUID id, Slot slot, long now) {
        return BOOK.tryAdmit(id, slot, Caps.fromConfig(), now);
    }

    public static boolean refresh(UUID id, Slot slot, long now) {
        return BOOK.refresh(id, slot, Caps.fromConfig(), now);
    }

    public static void release(UUID id) {
        BOOK.release(id);
    }

    public static boolean isAdmitted(UUID id) {
        return BOOK.isAdmitted(id);
    }

    public static int admittedCount() {
        return BOOK.admittedCount();
    }

    public static void clear() {
        BOOK.clear();
    }

    private PerformanceAdmission() {}
}

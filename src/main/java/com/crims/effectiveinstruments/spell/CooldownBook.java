package com.crims.effectiveinstruments.spell;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Pure cooldown ledger: a performer-wide minimum interval plus a per-spell
 * cooldown shared across every aura alias of that spell (two instruments mapped
 * to Healing Circle share one Healing Circle cooldown). Times are absolute
 * overworld game-time ticks — monotonic across restarts because game time is
 * saved with the world — never JVM wall-clock time.
 *
 * <p>Persisted by {@link SpellCooldownLedger} so relogging, changing dimension or
 * reloading the configuration cannot bypass a cooldown.
 */
public final class CooldownBook {

    /** Entries older than this past their expiry are pruned. */
    static final long PRUNE_GRACE_TICKS = 200;

    private final Map<UUID, Long> performerReadyAt = new HashMap<>();
    private final Map<UUID, Map<String, Long>> spellReadyAt = new HashMap<>();

    /** Earliest tick the performer may commit any spell (EI minimum interval). */
    public long performerReadyAt(UUID performer) {
        return performerReadyAt.getOrDefault(performer, Long.MIN_VALUE);
    }

    /** Earliest tick the performer may commit {@code spellId} (EI per-spell cooldown). */
    public long spellReadyAt(UUID performer, String spellId) {
        Map<String, Long> m = spellReadyAt.get(performer);
        return m == null ? Long.MIN_VALUE : m.getOrDefault(spellId, Long.MIN_VALUE);
    }

    /** Combined readiness for one spell. */
    public long readyAt(UUID performer, String spellId) {
        return Math.max(performerReadyAt(performer), spellReadyAt(performer, spellId));
    }

    /**
     * Reserve a commit at {@code now}: the performer may not commit again for
     * {@code minIntervalTicks}, and this spell not for {@code spellCooldownTicks}
     * ({@code 0} when the native per-player cooldown is the authority).
     * Never shortens an existing lock.
     */
    public void commit(UUID performer, String spellId, long now, int minIntervalTicks, int spellCooldownTicks) {
        long nextAny = now + Math.max(0, minIntervalTicks);
        performerReadyAt.merge(performer, nextAny, Math::max);
        if (spellCooldownTicks > 0) {
            spellReadyAt.computeIfAbsent(performer, k -> new HashMap<>())
                    .merge(spellId, now + spellCooldownTicks, Math::max);
        }
    }

    /** Drop entries that expired more than {@link #PRUNE_GRACE_TICKS} ago. Returns true if anything changed. */
    public boolean prune(long now) {
        boolean changed = performerReadyAt.values().removeIf(t -> t + PRUNE_GRACE_TICKS < now);
        Iterator<Map.Entry<UUID, Map<String, Long>>> it = spellReadyAt.entrySet().iterator();
        while (it.hasNext()) {
            Map<String, Long> m = it.next().getValue();
            if (m.values().removeIf(t -> t + PRUNE_GRACE_TICKS < now)) changed = true;
            if (m.isEmpty()) {
                it.remove();
                changed = true;
            }
        }
        return changed;
    }

    /** Remaining ticks until {@code spellId} may be committed by this performer (0 = ready). */
    public long remaining(UUID performer, String spellId, long now) {
        long at = readyAt(performer, spellId);
        return at == Long.MIN_VALUE ? 0 : Math.max(0, at - now);
    }

    public int size() {
        return performerReadyAt.size() + spellReadyAt.values().stream().mapToInt(Map::size).sum();
    }

    Map<UUID, Long> performerEntries() {
        return performerReadyAt;
    }

    Map<UUID, Map<String, Long>> spellEntries() {
        return spellReadyAt;
    }

    void clear() {
        performerReadyAt.clear();
        spellReadyAt.clear();
    }
}

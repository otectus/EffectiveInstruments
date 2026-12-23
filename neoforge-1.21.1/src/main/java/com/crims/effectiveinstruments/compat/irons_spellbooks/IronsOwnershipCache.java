package com.crims.effectiveinstruments.compat.irons_spellbooks;

import io.redspace.ironsspellbooks.api.events.SetSummonOwnerEvent;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded, versioned last-known summon → owner relation. Modern Iron's resolves a
 * summoner with a live entity lookup ({@code SummonManager.getOwner}) that returns
 * null when the owner is unloaded or in another dimension; a known-owned summon
 * must not become an "enemy" just because that lookup failed. Fed by Iron's own
 * {@link SetSummonOwnerEvent} (authoritative on every ownership change) and by
 * every successful live lookup; evicted when the summon is destroyed.
 */
final class IronsOwnershipCache {

    static final int MAX_ENTRIES = 4096;

    /** Owner + version (bumped on every ownership change). */
    record Owner(UUID ownerId, long version) {}

    private static long versionCounter = 0;
    private static final Map<UUID, Owner> CACHE = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Owner> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    static synchronized void remember(UUID summonId, UUID ownerId) {
        Owner prev = CACHE.get(summonId);
        if (prev != null && prev.ownerId().equals(ownerId)) return;
        CACHE.put(summonId, new Owner(ownerId, ++versionCounter));
    }

    @Nullable
    static synchronized UUID lastKnown(UUID summonId) {
        Owner o = CACHE.get(summonId);
        return o == null ? null : o.ownerId();
    }

    static synchronized void forget(UUID summonId) {
        CACHE.remove(summonId);
    }

    static synchronized int size() {
        return CACHE.size();
    }

    static void onSetSummonOwner(SetSummonOwnerEvent event) {
        Entity summon = event.getSummon();
        Entity owner = event.getOwner();
        if (summon != null && owner != null) remember(summon.getUUID(), owner.getUUID());
    }

    static void onEntityLeave(EntityLeaveLevelEvent event) {
        Entity e = event.getEntity();
        if (e.getRemovalReason() != null && e.getRemovalReason().shouldDestroy()
                && IronsSpellbooksReflection.isMagicSummonEntity(e)) {
            forget(e.getUUID());
        }
    }

    private IronsOwnershipCache() {}
}

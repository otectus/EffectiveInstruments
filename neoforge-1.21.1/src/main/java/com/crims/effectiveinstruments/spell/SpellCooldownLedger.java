package com.crims.effectiveinstruments.spell;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Map;
import java.util.UUID;

/**
 * World-scoped persistence of {@link CooldownBook} (overworld SavedData
 * {@code effectiveinstruments_spell_cooldowns}). The scheduler reads and writes
 * it on the server thread; times are overworld game ticks.
 */
public final class SpellCooldownLedger extends SavedData {

    public static final String DATA_NAME = "effectiveinstruments_spell_cooldowns";
    /** Bound on persisted entries; the scheduler prunes long before this. */
    static final int MAX_ENTRIES = 16_384;

    private final CooldownBook book = new CooldownBook();

    public static SpellCooldownLedger get(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(SpellCooldownLedger::new, SpellCooldownLedger::load, null), DATA_NAME);
    }

    /** Overworld game time — the single clock every dimension's ledger entry uses. */
    public static long clock(MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    public CooldownBook book() {
        return book;
    }

    public void commit(UUID performer, String spellId, long now, int minInterval, int spellCooldown) {
        book.commit(performer, spellId, now, minInterval, spellCooldown);
        setDirty();
    }

    public void prune(long now) {
        if (book.prune(now)) setDirty();
    }

    private static SpellCooldownLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        SpellCooldownLedger ledger = new SpellCooldownLedger();
        int read = 0;
        ListTag performers = tag.getList("performers", Tag.TAG_COMPOUND);
        for (int i = 0; i < performers.size() && read < MAX_ENTRIES; i++) {
            CompoundTag e = performers.getCompound(i);
            if (!e.hasUUID("id")) continue;
            ledger.book.performerEntries().put(e.getUUID("id"), e.getLong("readyAt"));
            read++;
        }
        ListTag spells = tag.getList("spells", Tag.TAG_COMPOUND);
        for (int i = 0; i < spells.size() && read < MAX_ENTRIES; i++) {
            CompoundTag e = spells.getCompound(i);
            if (!e.hasUUID("id")) continue;
            String spell = e.getString("spell");
            if (spell.isEmpty() || spell.length() > 128) continue;
            ledger.book.spellEntries().computeIfAbsent(e.getUUID("id"), k -> new java.util.HashMap<>())
                    .put(spell, e.getLong("readyAt"));
            read++;
        }
        return ledger;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag performers = new ListTag();
        for (Map.Entry<UUID, Long> e : book.performerEntries().entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putUUID("id", e.getKey());
            c.putLong("readyAt", e.getValue());
            performers.add(c);
        }
        ListTag spells = new ListTag();
        for (Map.Entry<UUID, Map<String, Long>> e : book.spellEntries().entrySet()) {
            for (Map.Entry<String, Long> s : e.getValue().entrySet()) {
                CompoundTag c = new CompoundTag();
                c.putUUID("id", e.getKey());
                c.putString("spell", s.getKey());
                c.putLong("readyAt", s.getValue());
                spells.add(c);
            }
        }
        tag.put("performers", performers);
        tag.put("spells", spells);
        return tag;
    }
}

package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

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
    private static final Codec<SpellCooldownLedger> CODEC =
            CompoundTag.CODEC.xmap(SpellCooldownLedger::load, l -> l.save(new CompoundTag()));
    private static final SavedDataType<SpellCooldownLedger> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, DATA_NAME),
            SpellCooldownLedger::new,
            CODEC);

    private final CooldownBook book = new CooldownBook();

    public static SpellCooldownLedger get(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(TYPE);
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

    private static SpellCooldownLedger load(CompoundTag tag) {
        SpellCooldownLedger ledger = new SpellCooldownLedger();
        int read = 0;
        ListTag performers = tag.getListOrEmpty("performers");
        for (int i = 0; i < performers.size() && read < MAX_ENTRIES; i++) {
            CompoundTag e = performers.getCompoundOrEmpty(i);
            int[] rawUuid = e.getIntArray("id").orElse(null);
            if (rawUuid == null || rawUuid.length != 4) continue;
            ledger.book.performerEntries().put(UUIDUtil.uuidFromIntArray(rawUuid), e.getLongOr("readyAt", 0L));
            read++;
        }
        ListTag spells = tag.getListOrEmpty("spells");
        for (int i = 0; i < spells.size() && read < MAX_ENTRIES; i++) {
            CompoundTag e = spells.getCompoundOrEmpty(i);
            int[] rawUuid = e.getIntArray("id").orElse(null);
            if (rawUuid == null || rawUuid.length != 4) continue;
            String spell = e.getStringOr("spell", "");
            if (spell.isEmpty() || spell.length() > 128) continue;
            ledger.book.spellEntries().computeIfAbsent(UUIDUtil.uuidFromIntArray(rawUuid), k -> new java.util.HashMap<>())
                    .put(spell, e.getLongOr("readyAt", 0L));
            read++;
        }
        return ledger;
    }

    public CompoundTag save(CompoundTag tag) {
        ListTag performers = new ListTag();
        for (Map.Entry<UUID, Long> e : book.performerEntries().entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putIntArray("id", UUIDUtil.uuidToIntArray(e.getKey()));
            c.putLong("readyAt", e.getValue());
            performers.add(c);
        }
        ListTag spells = new ListTag();
        for (Map.Entry<UUID, Map<String, Long>> e : book.spellEntries().entrySet()) {
            for (Map.Entry<String, Long> s : e.getValue().entrySet()) {
                CompoundTag c = new CompoundTag();
                c.putIntArray("id", UUIDUtil.uuidToIntArray(e.getKey()));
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

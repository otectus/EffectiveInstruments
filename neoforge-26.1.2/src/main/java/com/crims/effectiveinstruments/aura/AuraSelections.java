package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 1.7.0: per-performer aura choice for each (tier, instrument), persisted as
 * {@link SavedData} on the overworld (handoff §2.4, §6, §8A). Replaces the
 * mobile-only {@code MobilePlayerSelection}; the same data file
 * ({@code effectiveinstruments_mobile_selections.dat}) is used.
 *
 * <p>Compatibility: the legacy {@code players} list (mobile explicit choices) is read
 * when no 1.7.0 {@code selections} list exists, and is still written for the mobile
 * explicit subset so a world opened again in 1.6.x keeps its mobile choices.
 * An absent entry means {@link SelectionMode#DEFAULT}.
 *
 * <p>Keys are performer UUIDs, so companion NPC choices (handoff §8B) live here too.
 * Server thread only.
 */
public final class AuraSelections extends SavedData {

    static final String DATA_NAME = EffectiveInstrumentsMod.MODID + "_mobile_selections";
    private static final int VERSION = 2;
    private static final Codec<AuraSelections> CODEC =
            CompoundTag.CODEC.xmap(AuraSelections::load, s -> s.save(new CompoundTag()));
    private static final SavedDataType<AuraSelections> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, DATA_NAME),
            AuraSelections::new,
            CODEC);

    /** One stored choice. */
    public record Choice(SelectionMode mode, @Nullable String auraId) {
        public static final Choice DEFAULT = new Choice(SelectionMode.DEFAULT, null);
        public static final Choice OFF = new Choice(SelectionMode.OFF, null);

        public static Choice explicit(String auraId) {
            return new Choice(SelectionMode.EXPLICIT, auraId);
        }
    }

    private record Key(BuffTier tier, Identifier instrument) {}

    private final Map<UUID, Map<Key, Choice>> choices = new HashMap<>();

    public Choice get(UUID performer, BuffTier tier, @Nullable Identifier instrument) {
        if (instrument == null) return Choice.DEFAULT;
        Map<Key, Choice> m = choices.get(performer);
        if (m == null) return Choice.DEFAULT;
        Choice c = m.get(new Key(tier, instrument));
        return c == null ? Choice.DEFAULT : c;
    }

    /** Store a choice; {@link SelectionMode#DEFAULT} removes the entry. */
    public void set(UUID performer, BuffTier tier, Identifier instrument, Choice choice) {
        Key key = new Key(tier, instrument);
        if (choice.mode() == SelectionMode.DEFAULT) {
            Map<Key, Choice> m = choices.get(performer);
            if (m != null && m.remove(key) != null) {
                if (m.isEmpty()) choices.remove(performer);
                setDirty();
            }
            return;
        }
        if (choice.mode() == SelectionMode.EXPLICIT && (choice.auraId() == null || choice.auraId().isEmpty())) {
            throw new IllegalArgumentException("explicit choice without aura id");
        }
        Choice previous = choices.computeIfAbsent(performer, id -> new LinkedHashMap<>()).put(key, choice);
        if (!choice.equals(previous)) setDirty();
    }

    /** Every stored choice of one performer (diagnostics). */
    public Map<String, Choice> describe(UUID performer) {
        Map<String, Choice> out = new LinkedHashMap<>();
        Map<Key, Choice> m = choices.get(performer);
        if (m != null) {
            for (Map.Entry<Key, Choice> e : m.entrySet()) {
                out.put(e.getKey().tier().name().toLowerCase(java.util.Locale.ROOT) + " " + e.getKey().instrument(), e.getValue());
            }
        }
        return out;
    }

    /** Forget a performer entirely (an NPC that died for good). */
    public void forget(UUID performer) {
        if (choices.remove(performer) != null) setDirty();
    }

    // --- Persistence ---

    public CompoundTag save(CompoundTag root) {
        root.putInt("version", VERSION);
        ListTag all = new ListTag();
        ListTag legacyPlayers = new ListTag();
        for (Map.Entry<UUID, Map<Key, Choice>> e : choices.entrySet()) {
            ListTag legacyEntries = new ListTag();
            for (Map.Entry<Key, Choice> c : e.getValue().entrySet()) {
                CompoundTag t = new CompoundTag();
                t.putIntArray("performer", UUIDUtil.uuidToIntArray(e.getKey()));
                t.putString("tier", c.getKey().tier() == BuffTier.MOBILE ? "mobile" : "stationary");
                t.putString("instrument", c.getKey().instrument().toString());
                t.putString("mode", c.getValue().mode().serializedName());
                if (c.getValue().auraId() != null) t.putString("aura", c.getValue().auraId());
                all.add(t);
                if (c.getKey().tier() == BuffTier.MOBILE && c.getValue().mode() == SelectionMode.EXPLICIT) {
                    CompoundTag legacy = new CompoundTag();
                    legacy.putString("instrument", c.getKey().instrument().toString());
                    legacy.putString("aura", c.getValue().auraId());
                    legacyEntries.add(legacy);
                }
            }
            if (!legacyEntries.isEmpty()) {
                CompoundTag p = new CompoundTag();
                p.putIntArray("player", UUIDUtil.uuidToIntArray(e.getKey()));
                p.put("entries", legacyEntries);
                legacyPlayers.add(p);
            }
        }
        root.put("selections", all);
        root.put("players", legacyPlayers);
        return root;
    }

    public static AuraSelections load(CompoundTag tag) {
        AuraSelections out = new AuraSelections();
        ListTag all = tag.getListOrEmpty("selections");
        if (!all.isEmpty()) {
            for (int i = 0; i < all.size(); i++) {
                CompoundTag t = all.getCompoundOrEmpty(i);
                int[] rawUuid = t.getIntArray("performer").orElse(null);
                if (rawUuid == null || rawUuid.length != 4) continue;
                UUID performer = UUIDUtil.uuidFromIntArray(rawUuid);
                String inst = t.getStringOr("instrument", "");
                Identifier instId = inst.isEmpty() ? null : Identifier.tryParse(inst);
                if (instId == null) continue;
                BuffTier tier = "mobile".equals(t.getStringOr("tier", "")) ? BuffTier.MOBILE : BuffTier.STATIONARY;
                SelectionMode mode = SelectionMode.fromSerialized(t.getStringOr("mode", ""));
                String aura = t.getString("aura").orElse(null);
                if (mode == SelectionMode.EXPLICIT && (aura == null || aura.isEmpty())) continue;
                if (mode == SelectionMode.DEFAULT) continue;
                out.choices.computeIfAbsent(performer, id -> new LinkedHashMap<>())
                        .put(new Key(tier, instId), new Choice(mode, mode == SelectionMode.EXPLICIT ? aura : null));
            }
            return out;
        }
        // Legacy (1.3.0–1.6.x): mobile explicit choices only.
        ListTag players = tag.getListOrEmpty("players");
        for (int i = 0; i < players.size(); i++) {
            CompoundTag playerTag = players.getCompoundOrEmpty(i);
            int[] rawUuid = playerTag.getIntArray("player").orElse(null);
            if (rawUuid == null || rawUuid.length != 4) continue;
            UUID id = UUIDUtil.uuidFromIntArray(rawUuid);
            ListTag entries = playerTag.getListOrEmpty("entries");
            for (int j = 0; j < entries.size(); j++) {
                CompoundTag entry = entries.getCompoundOrEmpty(j);
                String instrument = entry.getStringOr("instrument", "");
                String aura = entry.getStringOr("aura", "");
                if (instrument.isEmpty() || aura.isEmpty()) continue;
                Identifier instId = Identifier.tryParse(instrument);
                if (instId == null) continue;
                out.choices.computeIfAbsent(id, k -> new LinkedHashMap<>())
                        .put(new Key(BuffTier.MOBILE, instId), Choice.explicit(aura));
            }
        }
        return out;
    }

    /** Resolve-or-create on the overworld. A detached (non-persisted) instance before the overworld exists. */
    public static AuraSelections get(@Nullable MinecraftServer server) {
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld == null) return new AuraSelections();
        return overworld.getDataStorage().computeIfAbsent(TYPE);
    }
}

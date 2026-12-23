package com.crims.effectiveinstruments.performer.ai;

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
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 1.7.0 (handoff §8B): owner-controlled bard preferences, persisted per NPC UUID on
 * the overworld. Absent = {@link Mode#AUTOMATIC} (the established idle behaviour).
 * A "play a phrase" request is transient (not saved) and is honoured once, subject
 * to the same equipment, work/combat vetoes, cooldown and caps as an idle
 * performance. The NPC's aura choice lives in
 * {@link com.crims.effectiveinstruments.aura.AuraSelections} under its UUID.
 */
public final class CompanionSettings extends SavedData {

    static final String DATA_NAME = EffectiveInstrumentsMod.MODID + "_companions";
    private static final Codec<CompanionSettings> CODEC =
            CompoundTag.CODEC.xmap(CompanionSettings::load, s -> s.save(new CompoundTag()));
    private static final SavedDataType<CompanionSettings> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, DATA_NAME),
            CompanionSettings::new,
            CODEC);

    public enum Mode {
        /** Perform when idle (default). */
        AUTOMATIC,
        /** Never start a performance on its own. */
        QUIET;

        public String serializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final Map<UUID, Mode> modes = new HashMap<>();
    /** Transient: performer → game time a phrase was requested. */
    private static final Map<UUID, Long> PHRASE_REQUESTS = new HashMap<>();

    public Mode mode(UUID npc) {
        return modes.getOrDefault(npc, Mode.AUTOMATIC);
    }

    public void setMode(UUID npc, Mode mode) {
        Mode prev = mode == Mode.AUTOMATIC ? modes.remove(npc) : modes.put(npc, mode);
        if (prev != mode) setDirty();
    }

    public void forget(UUID npc) {
        if (modes.remove(npc) != null) setDirty();
    }

    /** Ask a performer to play one phrase now (honoured once, within ~10 s). */
    public static void requestPhrase(UUID npc, long gameTime) {
        PHRASE_REQUESTS.put(npc, gameTime);
    }

    /** Consume a pending phrase request no older than 200 ticks. */
    public static boolean consumePhraseRequest(UUID npc, long gameTime) {
        Long t = PHRASE_REQUESTS.get(npc);
        if (t == null) return false;
        if (gameTime < t || gameTime - t > 200) {
            PHRASE_REQUESTS.remove(npc);
            return false;
        }
        return true;
    }

    public static void clearPhraseRequest(UUID npc) {
        PHRASE_REQUESTS.remove(npc);
    }

    public static boolean hasPhraseRequest(UUID npc) {
        return PHRASE_REQUESTS.containsKey(npc);
    }

    public static void clearTransient() {
        PHRASE_REQUESTS.clear();
    }

    public CompoundTag save(CompoundTag root) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Mode> e : modes.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putIntArray("npc", UUIDUtil.uuidToIntArray(e.getKey()));
            t.putString("mode", e.getValue().serializedName());
            list.add(t);
        }
        root.put("bards", list);
        return root;
    }

    public static CompanionSettings load(CompoundTag tag) {
        CompanionSettings out = new CompanionSettings();
        ListTag list = tag.getListOrEmpty("bards");
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompoundOrEmpty(i);
            int[] rawUuid = t.getIntArray("npc").orElse(null);
            if (rawUuid == null || rawUuid.length != 4) continue;
            Mode m = "quiet".equals(t.getStringOr("mode", "")) ? Mode.QUIET : Mode.AUTOMATIC;
            if (m != Mode.AUTOMATIC) out.modes.put(UUIDUtil.uuidFromIntArray(rawUuid), m);
        }
        return out;
    }

    public static CompanionSettings get(@Nullable MinecraftServer server) {
        ServerLevel overworld = server == null ? null : server.getLevel(Level.OVERWORLD);
        if (overworld == null) return new CompanionSettings();
        return overworld.getDataStorage().computeIfAbsent(TYPE);
    }
}

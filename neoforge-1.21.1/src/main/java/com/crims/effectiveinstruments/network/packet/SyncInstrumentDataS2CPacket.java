package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.client.ClientInstrumentData;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.config.InstrumentDurabilityConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SyncInstrumentDataS2CPacket implements CustomPacketPayload {
    public static final Type<SyncInstrumentDataS2CPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "sync_instrument_data"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SyncInstrumentDataS2CPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), SyncInstrumentDataS2CPacket::decode);

    static final int MAX_ENTRIES = 2048;

    /** Wear policy shown in tooltips. */
    public record Policy(boolean enabled, boolean creativeImmunity, int costPerNote, int costPerMobilePulse,
                         int offensiveMultiplier, boolean practiceWears, int defaultMax) {}

    public final Policy policy;
    public final Map<ResourceLocation, InstrumentDurabilityConfig.Entry> entries;
    public final Set<ResourceLocation> instruments;

    public SyncInstrumentDataS2CPacket(Policy policy, Map<ResourceLocation, InstrumentDurabilityConfig.Entry> entries,
                                       Set<ResourceLocation> instruments) {
        this.policy = policy;
        this.entries = entries;
        this.instruments = instruments;
    }

    public static SyncInstrumentDataS2CPacket fromServer() {
        Policy policy = new Policy(
                EIServerConfig.isDurabilityEnabledSafe(),
                EIServerConfig.safe(EIServerConfig.DURABILITY_CREATIVE_IMMUNITY, Boolean.TRUE),
                EIServerConfig.safe(EIServerConfig.DURABILITY_COST_PER_NOTE, 1),
                EIServerConfig.safe(EIServerConfig.DURABILITY_COST_PER_MOBILE_PULSE, 1),
                EIServerConfig.safe(EIServerConfig.OFFENSIVE_DURABILITY_COST_MULT, 2),
                EIServerConfig.safe(EIServerConfig.PRACTICE_MODE_WEARS_INSTRUMENT, Boolean.TRUE),
                EIServerConfig.getDurabilityDefaultMaxSafe());
        Map<ResourceLocation, InstrumentDurabilityConfig.Entry> entries = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, InstrumentDurabilityConfig.Entry> e : InstrumentDurabilityConfig.all().entrySet()) {
            if (entries.size() >= MAX_ENTRIES) break;
            entries.put(e.getKey(), e.getValue());
        }
        Set<ResourceLocation> instruments = new java.util.LinkedHashSet<>();
        for (ResourceLocation id : InstrumentDurability.mappedInstruments()) {
            if (instruments.size() >= MAX_ENTRIES) break;
            instruments.add(id);
        }
        return new SyncInstrumentDataS2CPacket(policy, entries, instruments);
    }

    public static void encode(SyncInstrumentDataS2CPacket msg, FriendlyByteBuf buf) {
        Policy p = msg.policy;
        buf.writeBoolean(p.enabled());
        buf.writeBoolean(p.creativeImmunity());
        buf.writeVarInt(p.costPerNote());
        buf.writeVarInt(p.costPerMobilePulse());
        buf.writeVarInt(p.offensiveMultiplier());
        buf.writeBoolean(p.practiceWears());
        buf.writeVarInt(p.defaultMax());
        buf.writeVarInt(msg.entries.size());
        for (Map.Entry<ResourceLocation, InstrumentDurabilityConfig.Entry> e : msg.entries.entrySet()) {
            buf.writeResourceLocation(e.getKey());
            buf.writeVarInt(e.getValue().maxDurability());
            writeOptional(buf, e.getValue().repairMaterial());
            buf.writeVarInt(e.getValue().repairPerUnit());
        }
        buf.writeVarInt(msg.instruments.size());
        for (ResourceLocation id : msg.instruments) buf.writeResourceLocation(id);
    }

    public static SyncInstrumentDataS2CPacket decode(FriendlyByteBuf buf) {
        Policy policy = new Policy(buf.readBoolean(), buf.readBoolean(), clamp(buf.readVarInt(), 0, 64),
                clamp(buf.readVarInt(), 0, 64), clamp(buf.readVarInt(), 1, 64), buf.readBoolean(),
                clamp(buf.readVarInt(), 1, InstrumentDurabilityConfig.MAX_DURABILITY_CAP));
        int n = count(buf.readVarInt());
        Map<ResourceLocation, InstrumentDurabilityConfig.Entry> entries = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            ResourceLocation id = buf.readResourceLocation();
            int max = clamp(buf.readVarInt(), 1, InstrumentDurabilityConfig.MAX_DURABILITY_CAP);
            ResourceLocation material = readOptional(buf);
            int per = clamp(buf.readVarInt(), 1, max);
            entries.put(id, new InstrumentDurabilityConfig.Entry(max, material, per));
        }
        int m = count(buf.readVarInt());
        List<ResourceLocation> instruments = new ArrayList<>(m);
        for (int i = 0; i < m; i++) instruments.add(buf.readResourceLocation());
        return new SyncInstrumentDataS2CPacket(policy, entries, new java.util.LinkedHashSet<>(instruments));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SyncInstrumentDataS2CPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) ClientInstrumentData.accept(msg);
        });
    }

    private static int count(int n) {
        if (n < 0 || n > MAX_ENTRIES) throw new DecoderException("EI instrument data: count " + n + " outside 0.." + MAX_ENTRIES);
        return n;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static void writeOptional(FriendlyByteBuf buf, @Nullable ResourceLocation rl) {
        buf.writeBoolean(rl != null);
        if (rl != null) buf.writeResourceLocation(rl);
    }

    @Nullable
    private static ResourceLocation readOptional(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readResourceLocation() : null;
    }
}

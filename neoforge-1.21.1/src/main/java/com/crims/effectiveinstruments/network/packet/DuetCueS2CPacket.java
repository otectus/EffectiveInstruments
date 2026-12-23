package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.client.ClientDuetCues;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

public class DuetCueS2CPacket implements CustomPacketPayload {
    public static final Type<DuetCueS2CPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "duet_cue"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DuetCueS2CPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), DuetCueS2CPacket::decode);

    static final int MAX_PERFORMERS = 8;

    public final List<Vec3> positions;
    public final int color;
    public final boolean sound;

    public DuetCueS2CPacket(List<Vec3> positions, int color, boolean sound) {
        this.positions = List.copyOf(positions.size() > MAX_PERFORMERS ? positions.subList(0, MAX_PERFORMERS) : positions);
        this.color = color;
        this.sound = sound;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(DuetCueS2CPacket m, FriendlyByteBuf buf) {
        buf.writeVarInt(m.positions.size());
        for (Vec3 v : m.positions) {
            buf.writeDouble(v.x);
            buf.writeDouble(v.y);
            buf.writeDouble(v.z);
        }
        buf.writeInt(m.color);
        buf.writeBoolean(m.sound);
    }

    public static DuetCueS2CPacket decode(FriendlyByteBuf buf) {
        int n = Math.max(0, Math.min(MAX_PERFORMERS, buf.readVarInt()));
        List<Vec3> pos = new ArrayList<>(n);
        for (int i = 0; i < n; i++) pos.add(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()));
        return new DuetCueS2CPacket(pos, buf.readInt(), buf.readBoolean());
    }

    public static void handle(DuetCueS2CPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) ClientDuetCues.accept(msg);
        });
    }
}

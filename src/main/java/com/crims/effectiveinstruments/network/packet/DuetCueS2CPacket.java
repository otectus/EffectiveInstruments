package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.client.ClientDuetCues;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server → nearby clients (1.7.0, handoff §8D): a duet formed — draw a short visual
 * accent linking the performers and optionally play a local chime. Cosmetic only;
 * each client can turn either part off.
 */
public class DuetCueS2CPacket {

    static final int MAX_PERFORMERS = 8;

    public final List<Vec3> positions;
    public final int color;
    public final boolean sound;

    public DuetCueS2CPacket(List<Vec3> positions, int color, boolean sound) {
        this.positions = List.copyOf(positions.size() > MAX_PERFORMERS ? positions.subList(0, MAX_PERFORMERS) : positions);
        this.color = color;
        this.sound = sound;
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

    public static void handle(DuetCueS2CPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientDuetCues.accept(msg)));
        ctx.setPacketHandled(true);
    }
}

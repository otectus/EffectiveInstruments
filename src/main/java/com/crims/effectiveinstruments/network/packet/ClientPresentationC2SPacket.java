package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.spell.PresentationPrefs;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client → server: the player's EI presentation preferences ({@code particlesMode},
 * {@code reducedMotion}). The server uses them only to limit the native
 * particles and camera shake of <em>EI-originated</em> casts sent to this player;
 * nobody's ordinary Iron's spells are affected.
 */
public class ClientPresentationC2SPacket {
    private final int particlesMode;
    private final boolean reducedMotion;

    public ClientPresentationC2SPacket(int particlesMode, boolean reducedMotion) {
        this.particlesMode = particlesMode;
        this.reducedMotion = reducedMotion;
    }

    public static void encode(ClientPresentationC2SPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.particlesMode);
        buf.writeBoolean(msg.reducedMotion);
    }

    public static ClientPresentationC2SPacket decode(FriendlyByteBuf buf) {
        return new ClientPresentationC2SPacket(buf.readByte(), buf.readBoolean());
    }

    public static void handle(ClientPresentationC2SPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null) return;
            PresentationPrefs.accept(sender, msg.particlesMode, msg.reducedMotion);
        });
        ctx.setPacketHandled(true);
    }
}

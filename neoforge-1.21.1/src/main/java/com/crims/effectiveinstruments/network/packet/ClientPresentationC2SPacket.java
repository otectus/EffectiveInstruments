package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.spell.PresentationPrefs;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public class ClientPresentationC2SPacket implements CustomPacketPayload {
    public static final Type<ClientPresentationC2SPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "client_presentation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientPresentationC2SPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), ClientPresentationC2SPacket::decode);

    private final int particlesMode;
    private final boolean reducedMotion;

    public ClientPresentationC2SPacket(int particlesMode, boolean reducedMotion) {
        this.particlesMode = particlesMode;
        this.reducedMotion = reducedMotion;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(ClientPresentationC2SPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.particlesMode);
        buf.writeBoolean(msg.reducedMotion);
    }

    public static ClientPresentationC2SPacket decode(FriendlyByteBuf buf) {
        return new ClientPresentationC2SPacket(buf.readByte(), buf.readBoolean());
    }

    public static void handle(ClientPresentationC2SPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sender) {
                PresentationPrefs.accept(sender, msg.particlesMode, msg.reducedMotion);
            }
        });
    }
}

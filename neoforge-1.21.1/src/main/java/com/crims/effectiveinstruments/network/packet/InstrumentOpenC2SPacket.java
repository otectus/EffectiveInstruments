package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public class InstrumentOpenC2SPacket implements CustomPacketPayload {
    public static final Type<InstrumentOpenC2SPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "instrument_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, InstrumentOpenC2SPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), InstrumentOpenC2SPacket::decode);

    private final ResourceLocation instrumentId;
    private final boolean mobileTier;
    private final boolean close;

    public InstrumentOpenC2SPacket(ResourceLocation instrumentId) {
        this(instrumentId, false, false);
    }

    public InstrumentOpenC2SPacket(ResourceLocation instrumentId, boolean mobileTier) {
        this(instrumentId, mobileTier, false);
    }

    public InstrumentOpenC2SPacket(ResourceLocation instrumentId, boolean mobileTier, boolean close) {
        this.instrumentId = instrumentId;
        this.mobileTier = mobileTier;
        this.close = close;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(InstrumentOpenC2SPacket msg, FriendlyByteBuf buf) {
        buf.writeResourceLocation(msg.instrumentId);
        buf.writeBoolean(msg.mobileTier);
        buf.writeBoolean(msg.close);
    }

    public static InstrumentOpenC2SPacket decode(FriendlyByteBuf buf) {
        return new InstrumentOpenC2SPacket(buf.readResourceLocation(), buf.readBoolean(), buf.readBoolean());
    }

    public static void handle(InstrumentOpenC2SPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sender)) return;
            if (msg.mobileTier) {
                if (msg.close) {
                    ImmersiveMelodiesAuraHandler.onScreenClosed(sender, msg.instrumentId);
                } else {
                    ImmersiveMelodiesAuraHandler.onScreenOpened(sender, msg.instrumentId);
                }
                return;
            }
            if (msg.close) return;
            AuraManager.PlayerAuraState state = AuraManager.getState(sender.getUUID());
            long now = sender.level().getGameTime();
            if (state != null) {
                if (GameClock.within(now, state.getLastOpenPacketTick(), 5)) return;
                state.markOpenPacketTime(now);
            }
            AuraManager.onInstrumentIdReceived(sender, msg.instrumentId);
        });
    }
}

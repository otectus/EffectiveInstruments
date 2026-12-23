package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.AuraSelections;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import javax.annotation.Nullable;

public class SelectAuraC2SPacket implements CustomPacketPayload {
    public static final Type<SelectAuraC2SPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "select_aura"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SelectAuraC2SPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), SelectAuraC2SPacket::decode);

    private final BuffTier tier;
    @Nullable private final ResourceLocation instrumentId;
    private final SelectionMode mode;
    private final String auraId;
    private final long catalogRevision;

    public SelectAuraC2SPacket(BuffTier tier, @Nullable ResourceLocation instrumentId, SelectionMode mode,
                               @Nullable String auraId, long catalogRevision) {
        this.tier = tier;
        this.instrumentId = instrumentId;
        this.mode = mode;
        this.auraId = auraId == null ? "" : auraId;
        this.catalogRevision = catalogRevision;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(SelectAuraC2SPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.tier.ordinal());
        buf.writeBoolean(msg.instrumentId != null);
        if (msg.instrumentId != null) buf.writeResourceLocation(msg.instrumentId);
        buf.writeByte(msg.mode.ordinal());
        buf.writeUtf(msg.auraId, 64);
        buf.writeVarLong(msg.catalogRevision);
    }

    public static SelectAuraC2SPacket decode(FriendlyByteBuf buf) {
        BuffTier tier = buf.readByte() == BuffTier.MOBILE.ordinal() ? BuffTier.MOBILE : BuffTier.STATIONARY;
        ResourceLocation instrument = buf.readBoolean() ? buf.readResourceLocation() : null;
        SelectionMode mode = SelectionMode.byOrdinal(buf.readByte());
        String aura = buf.readUtf(64);
        long revision = buf.readVarLong();
        return new SelectAuraC2SPacket(tier, instrument, mode, aura, revision);
    }

    public static void handle(SelectAuraC2SPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sender)) return;
            if (msg.mode == SelectionMode.EXPLICIT && msg.auraId.isEmpty()) return;
            AuraSelections.Choice choice = switch (msg.mode) {
                case DEFAULT -> AuraSelections.Choice.DEFAULT;
                case OFF -> AuraSelections.Choice.OFF;
                case EXPLICIT -> AuraSelections.Choice.explicit(msg.auraId);
            };
            if (msg.mode == SelectionMode.EXPLICIT && msg.catalogRevision != AuraRegistry.revision()) {
                EIPacketHandler.sendToPlayer(SyncAuraCatalogS2CPacket.fromServer(), sender);
                if (msg.tier == BuffTier.MOBILE) ImmersiveMelodiesAuraHandler.resendSelection(sender, msg.instrumentId);
                else AuraManager.resendSelection(sender);
                return;
            }
            if (msg.tier == BuffTier.MOBILE) {
                if (msg.instrumentId != null) ImmersiveMelodiesAuraHandler.selectMobile(sender, msg.instrumentId, choice);
            } else {
                AuraManager.selectStationary(sender, msg.instrumentId, choice);
            }
        });
    }
}

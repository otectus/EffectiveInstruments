package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.aura.SelectionRules;
import com.crims.effectiveinstruments.client.event.AuraOverlayInjector;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import javax.annotation.Nullable;

public class SyncAuraSelectionS2CPacket implements CustomPacketPayload {
    public static final Type<SyncAuraSelectionS2CPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "sync_aura_selection"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SyncAuraSelectionS2CPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), SyncAuraSelectionS2CPacket::decode);

    public final BuffTier tier;
    @Nullable public final ResourceLocation instrumentId;
    public final SelectionMode mode;
    @Nullable public final String auraId;
    public final SelectionRules.Reason reason;
    public final boolean rejected;
    public final long revision;

    public SyncAuraSelectionS2CPacket(BuffTier tier, @Nullable ResourceLocation instrumentId, SelectionMode mode,
                                      @Nullable String auraId, SelectionRules.Reason reason, boolean rejected,
                                      long revision) {
        this.tier = tier;
        this.instrumentId = instrumentId;
        this.mode = mode;
        this.auraId = auraId;
        this.reason = reason;
        this.rejected = rejected;
        this.revision = revision;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(SyncAuraSelectionS2CPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.tier.ordinal());
        buf.writeBoolean(msg.instrumentId != null);
        if (msg.instrumentId != null) buf.writeResourceLocation(msg.instrumentId);
        buf.writeByte(msg.mode.ordinal());
        buf.writeUtf(msg.auraId == null ? "" : msg.auraId, 64);
        buf.writeByte(msg.reason.ordinal());
        buf.writeBoolean(msg.rejected);
        buf.writeVarLong(msg.revision);
    }

    public static SyncAuraSelectionS2CPacket decode(FriendlyByteBuf buf) {
        BuffTier tier = buf.readByte() == BuffTier.MOBILE.ordinal() ? BuffTier.MOBILE : BuffTier.STATIONARY;
        ResourceLocation instrument = buf.readBoolean() ? buf.readResourceLocation() : null;
        SelectionMode mode = SelectionMode.byOrdinal(buf.readByte());
        String aura = buf.readUtf(64);
        int r = buf.readByte();
        SelectionRules.Reason[] reasons = SelectionRules.Reason.values();
        SelectionRules.Reason reason = r >= 0 && r < reasons.length ? reasons[r] : SelectionRules.Reason.NO_MAPPING;
        boolean rejected = buf.readBoolean();
        long revision = buf.readVarLong();
        return new SyncAuraSelectionS2CPacket(tier, instrument, mode, aura.isEmpty() ? null : aura, reason, rejected, revision);
    }

    public static void handle(SyncAuraSelectionS2CPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) AuraOverlayInjector.onServerSelection(msg);
        });
    }
}

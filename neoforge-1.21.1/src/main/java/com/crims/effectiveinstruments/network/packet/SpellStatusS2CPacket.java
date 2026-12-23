package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.client.ClientSpellStatus;
import com.crims.effectiveinstruments.spell.SpellStatus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public class SpellStatusS2CPacket implements CustomPacketPayload {
    public static final Type<SpellStatusS2CPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "spell_status"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SpellStatusS2CPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), SpellStatusS2CPacket::decode);

    static final int MAX_ID = 64;
    static final int MAX_REASON = 128;

    private final String auraId;
    private final SpellStatus status;
    private final int remainingTicks;
    private final String reasonKey;
    private final boolean mobile;

    public SpellStatusS2CPacket(String auraId, SpellStatus status, int remainingTicks, String reasonKey, boolean mobile) {
        this.auraId = auraId;
        this.status = status;
        this.remainingTicks = Math.max(0, remainingTicks);
        this.reasonKey = reasonKey == null ? "" : reasonKey;
        this.mobile = mobile;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(SpellStatusS2CPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.auraId, MAX_ID);
        buf.writeByte(msg.status.ordinal());
        buf.writeVarInt(msg.remainingTicks);
        buf.writeUtf(msg.reasonKey, MAX_REASON);
        buf.writeBoolean(msg.mobile);
    }

    public static SpellStatusS2CPacket decode(FriendlyByteBuf buf) {
        String aura = buf.readUtf(MAX_ID);
        SpellStatus status = SpellStatus.byOrdinal(buf.readByte());
        int remaining = Math.max(0, Math.min(buf.readVarInt(), 72_000 * 10));
        String reason = buf.readUtf(MAX_REASON);
        boolean mobile = buf.readBoolean();
        return new SpellStatusS2CPacket(aura, status, remaining, reason, mobile);
    }

    public static void handle(SpellStatusS2CPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) {
                ClientSpellStatus.accept(msg.auraId, msg.status, msg.remainingTicks, msg.reasonKey, msg.mobile);
            }
        });
    }
}

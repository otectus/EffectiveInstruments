package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.client.ClientSpellStatus;
import com.crims.effectiveinstruments.spell.SpellStatus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server → performing player: the state of their own musical spell performance
 * (Playing / Preparing spell / Ready / Spell ready in … / No valid targets /
 * denied with a reason). Sent on change and at a bounded refresh cadence.
 */
public class SpellStatusS2CPacket {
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

    public static void handle(SpellStatusS2CPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                ClientSpellStatus.accept(msg.auraId, msg.status, msg.remainingTicks, msg.reasonKey, msg.mobile)));
        ctx.setPacketHandled(true);
    }
}

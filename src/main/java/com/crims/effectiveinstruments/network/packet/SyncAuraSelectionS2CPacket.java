package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.aura.SelectionRules;
import com.crims.effectiveinstruments.client.event.AuraOverlayInjector;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * Server → client: the authoritative aura choice for one instrument and tier
 * (1.7.0, protocol 6). Sent after an instrument opens, after every selection
 * request (accepted, rejected or throttled — {@code rejected} tells the UI to
 * revert), on login and after a reload changed the outcome. The client never keeps
 * its own override: what this packet says is what the server runs.
 */
public class SyncAuraSelectionS2CPacket {

    public final BuffTier tier;
    @Nullable public final ResourceLocation instrumentId;
    public final SelectionMode mode;
    /** Resolved aura that runs, or {@code null} (Off / none). */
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

    public static void handle(SyncAuraSelectionS2CPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> AuraOverlayInjector.onServerSelection(msg)));
        ctx.setPacketHandled(true);
    }
}

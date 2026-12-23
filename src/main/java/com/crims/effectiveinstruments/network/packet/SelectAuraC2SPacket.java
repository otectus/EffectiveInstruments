package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.AuraSelections;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * Client → server: choose what an instrument does (1.7.0, protocol 6).
 *
 * <p>{@code mode} is {@link SelectionMode#DEFAULT} ("Use instrument default"),
 * {@link SelectionMode#OFF} ("Off / practice") or {@link SelectionMode#EXPLICIT}
 * with an aura id. The server validates an explicit choice against the
 * instrument's allowed list (the same rule the client's selector uses), persists
 * it per instrument, and always answers with {@link SyncAuraSelectionS2CPacket}.
 * A choice made against a stale catalog revision is rejected and the current
 * catalog is re-sent.
 */
public class SelectAuraC2SPacket {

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

    public static void handle(SelectAuraC2SPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null) return;
            if (msg.mode == SelectionMode.EXPLICIT && msg.auraId.isEmpty()) return;
            AuraSelections.Choice choice = switch (msg.mode) {
                case DEFAULT -> AuraSelections.Choice.DEFAULT;
                case OFF -> AuraSelections.Choice.OFF;
                case EXPLICIT -> AuraSelections.Choice.explicit(msg.auraId);
            };
            if (msg.mode == SelectionMode.EXPLICIT && msg.catalogRevision != AuraRegistry.revision()) {
                // The id's meaning may have changed: resync instead of guessing.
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
        ctx.setPacketHandled(true);
    }
}

package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client → server: an instrument screen opened or closed (annotation only — the
 * backend's own server events stay authoritative where they exist).
 *
 * <p>1.7.0 (handoff §2.3): opens are throttled (5 ticks) per player; a close is
 * never throttled and is idempotent — it applies to the matching session at once,
 * so a quick open/close cannot leave a screen recorded as open.
 */
public class InstrumentOpenC2SPacket {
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

    public static void encode(InstrumentOpenC2SPacket msg, FriendlyByteBuf buf) {
        buf.writeResourceLocation(msg.instrumentId);
        buf.writeBoolean(msg.mobileTier);
        buf.writeBoolean(msg.close);
    }

    public static InstrumentOpenC2SPacket decode(FriendlyByteBuf buf) {
        return new InstrumentOpenC2SPacket(buf.readResourceLocation(), buf.readBoolean(), buf.readBoolean());
    }

    public static void handle(InstrumentOpenC2SPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer sender = ctx.getSender();
            if (sender == null) return;
            if (msg.mobileTier) {
                if (msg.close) {
                    ImmersiveMelodiesAuraHandler.onScreenClosed(sender, msg.instrumentId);
                } else {
                    ImmersiveMelodiesAuraHandler.onScreenOpened(sender, msg.instrumentId);
                }
                return;
            }
            if (msg.close) return; // stationary closes come from the backend's own event
            AuraManager.PlayerAuraState state = AuraManager.getState(sender.getUUID());
            long now = sender.level().getGameTime();
            if (state != null) {
                if (GameClock.within(now, state.getLastOpenPacketTick(), 5)) return;
                state.markOpenPacketTime(now);
            }
            AuraManager.onInstrumentIdReceived(sender, msg.instrumentId);
        });
        ctx.setPacketHandled(true);
    }
}

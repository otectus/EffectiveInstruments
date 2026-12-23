package com.crims.effectiveinstruments.client;

import com.crims.effectiveinstruments.config.InstrumentDurabilityConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.network.packet.SyncInstrumentDataS2CPacket;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import javax.annotation.Nullable;

/**
 * 1.7.0: the server's durability view on the client (bars, tooltips, wear policy).
 * On an integrated server the common tables already hold the server's data, so only
 * the policy is recorded there.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientInstrumentData {

    @Nullable
    private static volatile SyncInstrumentDataS2CPacket.Policy policy;

    public static void accept(SyncInstrumentDataS2CPacket msg) {
        policy = msg.policy;
        if (Minecraft.getInstance().isLocalServer()) return;
        InstrumentDurabilityConfig.acceptClientSync(msg.entries);
        InstrumentDurability.acceptClientInstruments(msg.instruments, msg.policy.enabled(), msg.policy.defaultMax());
        InstrumentDurability.invalidateEntryCache();
    }

    /** Server wear policy, or {@code null} before the server sent it. */
    @Nullable
    public static SyncInstrumentDataS2CPacket.Policy policy() {
        return policy;
    }

    /** Disconnect: forget the server's view. */
    public static void clear() {
        policy = null;
        if (Minecraft.getInstance().isLocalServer()) return;
        InstrumentDurabilityConfig.clear();
        InstrumentDurability.acceptClientInstruments(java.util.Set.of(), false, 0);
        InstrumentDurability.invalidateEntryCache();
    }

    private ClientInstrumentData() {}
}

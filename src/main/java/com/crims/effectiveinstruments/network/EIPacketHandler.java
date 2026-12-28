package com.crims.effectiveinstruments.network;

import com.crims.effectiveinstruments.network.packet.*;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public class EIPacketHandler {
    // Protocol history:
    //   "4" — GitHub 1.4.1–1.6.0 (SelectAuraC2SPacket mobile instrument field).
    //   "5" — the published CurseForge 1.6.0 build (file 8387034: SyncAuraDataS2CPacket).
    //         1.7.0 changes every packet shape, so it cannot reuse this string.
    //   "6" — 1.7.0–1.7.2: server-resolved aura catalog, instrument data sync
    //         (durability view + server policy), selection modes and results,
    //         performance status, duet cues, spell status and client presentation.
    //   "7" — 1.8.0: extends SyncAuraCatalogS2CPacket with bounded per-instrument
    //         melodic activation policy, hint visibility, note domain, and
    //         visibility-filtered pattern views; extends PerformanceStatusS2CPacket
    //         with WAITING_PATTERN and PATTERN_UNSUPPORTED phases.
    //
    // Both predicates require EXACT equality: a client and server with different
    // protocol strings cannot connect (Forge rejects the handshake and names the
    // effectiveinstruments:main channel).
    public static final String PROTOCOL_VERSION = "7";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(EffectiveInstrumentsMod.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int id = 0;

    /**
     * Register every message with its declared direction (1.7.0): a message that
     * arrives in the wrong direction is rejected by Forge instead of being handled.
     */
    public static void register() {
        CHANNEL.messageBuilder(SelectAuraC2SPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SelectAuraC2SPacket::encode)
                .decoder(SelectAuraC2SPacket::decode)
                .consumerMainThread(SelectAuraC2SPacket::handle)
                .add();
        CHANNEL.messageBuilder(InstrumentOpenC2SPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(InstrumentOpenC2SPacket::encode)
                .decoder(InstrumentOpenC2SPacket::decode)
                .consumerMainThread(InstrumentOpenC2SPacket::handle)
                .add();
        CHANNEL.messageBuilder(SyncAuraSelectionS2CPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncAuraSelectionS2CPacket::encode)
                .decoder(SyncAuraSelectionS2CPacket::decode)
                .consumerMainThread(SyncAuraSelectionS2CPacket::handle)
                .add();
        CHANNEL.messageBuilder(SyncAuraCatalogS2CPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncAuraCatalogS2CPacket::encode)
                .decoder(SyncAuraCatalogS2CPacket::decode)
                .consumerMainThread(SyncAuraCatalogS2CPacket::handle)
                .add();
        CHANNEL.messageBuilder(SpellStatusS2CPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SpellStatusS2CPacket::encode)
                .decoder(SpellStatusS2CPacket::decode)
                .consumerMainThread(SpellStatusS2CPacket::handle)
                .add();
        CHANNEL.messageBuilder(ClientPresentationC2SPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ClientPresentationC2SPacket::encode)
                .decoder(ClientPresentationC2SPacket::decode)
                .consumerMainThread(ClientPresentationC2SPacket::handle)
                .add();
        // 1.7.0 (protocol 6)
        CHANNEL.messageBuilder(SyncInstrumentDataS2CPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncInstrumentDataS2CPacket::encode)
                .decoder(SyncInstrumentDataS2CPacket::decode)
                .consumerMainThread(SyncInstrumentDataS2CPacket::handle)
                .add();
        CHANNEL.messageBuilder(PerformanceStatusS2CPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PerformanceStatusS2CPacket::encode)
                .decoder(PerformanceStatusS2CPacket::decode)
                .consumerMainThread(PerformanceStatusS2CPacket::handle)
                .add();
        CHANNEL.messageBuilder(DuetCueS2CPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DuetCueS2CPacket::encode)
                .decoder(DuetCueS2CPacket::decode)
                .consumerMainThread(DuetCueS2CPacket::handle)
                .add();
    }

    public static void sendToServer(Object msg) {
        CHANNEL.sendToServer(msg);
    }

    public static void sendToPlayer(Object msg, ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg);
    }

    public static void sendToAll(Object msg) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), msg);
    }
}

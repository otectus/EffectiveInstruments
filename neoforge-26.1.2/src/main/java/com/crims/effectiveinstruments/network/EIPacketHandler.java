package com.crims.effectiveinstruments.network;

import com.crims.effectiveinstruments.client.ClientPacketSender;
import com.crims.effectiveinstruments.network.packet.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public class EIPacketHandler {
    public static final String PROTOCOL_VERSION = "7";

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToServer(
                SelectAuraC2SPacket.TYPE,
                SelectAuraC2SPacket.STREAM_CODEC,
                SelectAuraC2SPacket::handle);
        registrar.playToServer(
                InstrumentOpenC2SPacket.TYPE,
                InstrumentOpenC2SPacket.STREAM_CODEC,
                InstrumentOpenC2SPacket::handle);
        registrar.playToClient(
                SyncAuraSelectionS2CPacket.TYPE,
                SyncAuraSelectionS2CPacket.STREAM_CODEC,
                SyncAuraSelectionS2CPacket::handle);
        registrar.playToClient(
                SyncAuraCatalogS2CPacket.TYPE,
                SyncAuraCatalogS2CPacket.STREAM_CODEC,
                SyncAuraCatalogS2CPacket::handle);
        registrar.playToClient(
                SpellStatusS2CPacket.TYPE,
                SpellStatusS2CPacket.STREAM_CODEC,
                SpellStatusS2CPacket::handle);
        registrar.playToServer(
                ClientPresentationC2SPacket.TYPE,
                ClientPresentationC2SPacket.STREAM_CODEC,
                ClientPresentationC2SPacket::handle);
        registrar.playToClient(
                SyncInstrumentDataS2CPacket.TYPE,
                SyncInstrumentDataS2CPacket.STREAM_CODEC,
                SyncInstrumentDataS2CPacket::handle);
        registrar.playToClient(
                PerformanceStatusS2CPacket.TYPE,
                PerformanceStatusS2CPacket.STREAM_CODEC,
                PerformanceStatusS2CPacket::handle);
        registrar.playToClient(
                DuetCueS2CPacket.TYPE,
                DuetCueS2CPacket.STREAM_CODEC,
                DuetCueS2CPacket::handle);
    }

    public static void sendToServer(CustomPacketPayload msg) {
        if (FMLEnvironment.getDist().isClient()) {
            ClientPacketSender.sendToServer(msg);
        }
    }

    public static void sendToPlayer(CustomPacketPayload msg, ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, msg);
    }

    public static void sendToAll(CustomPacketPayload msg) {
        PacketDistributor.sendToAllPlayers(msg);
    }
}

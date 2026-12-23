package com.crims.effectiveinstruments.client;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/**
 * Client-package bridge for {@code ClientPacketDistributor#sendToServer}, keeping
 * {@code net.neoforged.neoforge.client.*} imports out of common networking code.
 */
public final class ClientPacketSender {

    public static void sendToServer(CustomPacketPayload msg) {
        ClientPacketDistributor.sendToServer(msg);
    }

    private ClientPacketSender() {}
}

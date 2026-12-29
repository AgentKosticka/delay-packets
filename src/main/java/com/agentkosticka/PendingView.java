package com.agentkosticka;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import java.util.List;

public final class PendingView {
    private static volatile List<Packet<?>> packets = List.of();
    private static net.minecraft.client.multiplayer.ClientLevel world;
    static void set(List<Packet<?>> next) { world = Minecraft.getInstance().level; packets = next; }
    public static boolean allowed(Minecraft client) {
        var server = client.getSingleplayerServer();
        return server != null && !server.isPublished() && client.player != null && client.level != null
                && PacketDelayClient.SETTINGS.showPending;
    }
    public static List<Packet<?>> packets(Minecraft client) {
        return allowed(client) && world == client.level ? packets : List.of();
    }
}

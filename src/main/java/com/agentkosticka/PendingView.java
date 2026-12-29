package com.agentkosticka;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import java.util.List;

public final class PendingView {
    private static DelayHandler handler;
    private static net.minecraft.client.multiplayer.ClientLevel world;
    static void set(DelayHandler next) { world = Minecraft.getInstance().level; handler = next; }
    public static void clear() { handler = null; world = null; }
    public static boolean allowed(Minecraft client) {
        var server = client.getSingleplayerServer();
        return server != null && !server.isPublished() && client.player != null && client.level != null
                && GhostAppearance.serverAlpha() > 0;
    }
    public static List<Packet<?>> packets(Minecraft client) {
        return allowed(client) && world == client.level && handler != null ? handler.pendingSnapshot() : List.of();
    }

    /** null means keep the last *absolute* render targets until vanilla finishes its queued reads. */
    public static List<Packet<?>> aligned(Minecraft client, java.util.function.BooleanSupplier vanillaReadsDrained) {
        return allowed(client) && world == client.level && handler != null ? handler.alignedPending(vanillaReadsDrained) : List.of();
    }
}

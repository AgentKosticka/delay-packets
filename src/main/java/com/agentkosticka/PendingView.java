package com.agentkosticka;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import java.util.List;

public final class PendingView {
    private static DelayHandler handler;
    private static net.minecraft.client.multiplayer.ClientLevel world;
    private static net.minecraft.client.multiplayer.ClientLevel predictionWorld;
    static void set(DelayHandler next) { world = Minecraft.getInstance().level; handler = next; }
    static void clearPending() { handler = null; world = null; }
    public static void clear() { clearPending(); predictionWorld = null; }
    static void predictionActive(Minecraft client, boolean active) {
        predictionWorld = active ? client.level : null;
    }
    public static boolean predictionActive(Minecraft client) {
        return allowed(client) && predictionWorld == client.level
                && GhostAppearance.serverAlpha(GhostAppearance.ServerCategory.BLOCK_OUTLINES) > 0;
    }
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

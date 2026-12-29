package com.agentkosticka;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.Connection;
import com.agentkosticka.mixin.ConnectionAccess;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.function.Function;

/** Game-thread producer; each connection transfers frames with its own queued writes. */
public final class GhostFrames {
    private static Function<LocalPlayer, GhostFrame> sampler = player -> null;
    private static LocalPlayer owner;
    private static DelayHandler.Sent latest;

    private GhostFrames() {}

    public static void register(Function<LocalPlayer, GhostFrame> capture) { sampler = capture; }

    /** Drop the historical avatar whenever it is hidden, retaining only movement coordinates. */
    private static boolean prepare(LocalPlayer player) {
        if (owner != player) { owner = player; latest = null; }
        boolean enabled = GhostAppearance.playerEnabled(Minecraft.getInstance());
        if (!enabled && latest != null && latest.frame() != null)
            latest = new DelayHandler.Sent(latest.position(), null);
        return enabled;
    }

    public static void capture(LocalPlayer player, Packet<?> packet, Connection connection) {
        boolean enabled = prepare(player);
        Position pos = latest == null ? Position.of(player) : latest.position();
        if (packet instanceof ServerboundMovePlayerPacket move) pos = pos.moved(move);
        GhostFrame frame = enabled ? sampler.apply(player) : null;
        latest = new DelayHandler.Sent(pos, frame);
        if (frame == null) return;
        var channel = ((ConnectionAccess)connection).delayPackets$channel();
        DelayHandler handler = channel == null ? null : channel.pipeline().get(DelayHandler.class);
        if (handler != null) handler.capture(packet, frame);
    }

    static DelayHandler.Sent initial(LocalPlayer player) {
        boolean enabled = prepare(player);
        Position pos = latest == null ? Position.of(player) : latest.position();
        GhostFrame frame = latest == null ? null : latest.frame();
        if (enabled && (frame == null || !frame.valid())) frame = sampler.apply(player);
        var sample = new DelayHandler.Sent(pos, enabled ? frame : null);
        // Older versions have no outbound capture hook. Never turn a one-off seed
        // into a perpetual movement baseline for those clients.
        if (latest != null) latest = sample;
        return sample;
    }

    static void dropHiddenFrame(LocalPlayer player) { prepare(player); }

    static void clear() { owner = null; latest = null; }

}

package com.agentkosticka;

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

    public static void capture(LocalPlayer player, Packet<?> packet, Connection connection) {
        var channel = ((ConnectionAccess)connection).delayPackets$channel();
        DelayHandler handler = channel == null ? null : channel.pipeline().get(DelayHandler.class);
        if (owner != player) { owner = player; latest = null; }
        GhostFrame frame = sampler.apply(player);
        if (frame == null) return;
        Position pos = latest == null ? Position.of(player) : latest.position();
        if (packet instanceof ServerboundMovePlayerPacket move) pos = pos.moved(move);
        latest = new DelayHandler.Sent(pos, frame);
        if (handler != null) handler.capture(packet, frame);
    }

    static DelayHandler.Sent initial(LocalPlayer player) {
        if (owner == player && latest != null && latest.frame().valid()) return latest;
        return new DelayHandler.Sent(Position.of(player), sampler.apply(player));
    }

    static void clear() { owner = null; latest = null; }

}

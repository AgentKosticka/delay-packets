package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundAddTransientBlockPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundMoveMinecartPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;

final class ExtraPackets {
    static void registerPreview() { PendingBlocks.register(); }

    static boolean swing(Packet<?> packet) {
        return packet instanceof net.minecraft.network.protocol.game.ServerboundPunchPacket;
    }

    static long retainedBytes(Packet<?> packet) {
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket chunk
                && chunk.chunkData() != null && chunk.lightData() != null) {
            var bytes = chunk.chunkData().getReadBuffer();
            try {
                return 16_384L + bytes.readableBytes() * 2L + lightBytes(chunk.lightData());
            } finally { bytes.release(); }
        }
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundLightUpdatePacket light
                && light.lightData() != null) return lightBytes(light.lightData());
        return -1;
    }

    private static long lightBytes(net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData light) {
        return 4096L + light.skyUpdates().stream().mapToLong(a -> a.length).sum()
                + light.blockUpdates().stream().mapToLong(a -> a.length).sum();
    }

    static boolean transfer(Packet<?> packet) {
        return packet instanceof ClientboundTransferPacket;
    }

    static boolean block(Packet<?> packet) {
        return packet instanceof ClientboundAddTransientBlockPacket;
    }

    static boolean entity(Packet<?> packet) {
        return packet instanceof ClientboundEntityPositionSyncPacket
                || packet instanceof ClientboundMoveMinecartPacket
                || packet instanceof ClientboundSwingAnimationPacket
                || packet instanceof ClientboundAddEntityMotionPacket;
    }
}

package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddTransientBlockPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundMoveMinecartPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;

final class ExtraPackets {
    static void registerPreview() {}
    static boolean swing(Packet<?> packet) { return false; }
    static long retainedBytes(Packet<?> packet) { return -1; }
    static boolean transfer(Packet<?> packet) {
        return packet instanceof ClientboundTransferPacket;
    }

    static boolean block(Packet<?> packet) {
        return packet instanceof ClientboundAddTransientBlockPacket;
    }

    static boolean entity(Packet<?> packet) {
        return packet instanceof ClientboundEntityPositionSyncPacket
                || packet instanceof ClientboundMoveMinecartPacket
                || packet instanceof ClientboundSwingAnimationPacket;
    }
}

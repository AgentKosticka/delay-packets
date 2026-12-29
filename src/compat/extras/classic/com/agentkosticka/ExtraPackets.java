package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddExperienceOrbPacket;

final class ExtraPackets {
    static void registerPreview() {}
    static boolean swing(Packet<?> packet) { return false; }
    static long retainedBytes(Packet<?> packet) { return -1; }
    static boolean transfer(Packet<?> packet) {
        return false;
    }

    static boolean block(Packet<?> packet) {
        return false;
    }

    static boolean entity(Packet<?> packet) {
        return packet instanceof ClientboundAddExperienceOrbPacket;
    }
}

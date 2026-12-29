package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;

final class Protocol {
    private Protocol() {}

    static boolean immediate(Packet<?> packet) {
        return packet instanceof ClientboundKeepAlivePacket || packet instanceof ServerboundKeepAlivePacket;
    }

    static boolean boundary(Packet<?> packet) {
        return packet instanceof ClientboundLoginPacket || packet instanceof ClientboundRespawnPacket;
    }

    static boolean disconnect(Packet<?> packet) {
        return packet instanceof ClientboundDisconnectPacket;
    }

    static boolean extraEntity(Packet<?> packet) {
        return packet instanceof ClientboundAddPlayerPacket || packet instanceof ClientboundAddExperienceOrbPacket;
    }
}

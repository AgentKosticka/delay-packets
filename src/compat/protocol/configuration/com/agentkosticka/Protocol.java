package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.protocol.common.*;

final class Protocol {
    private Protocol() {}

    static boolean immediate(Packet<?> packet) {
        return packet instanceof ClientboundKeepAlivePacket || packet instanceof ServerboundKeepAlivePacket;
    }

    static boolean boundary(Packet<?> packet) {
        return packet instanceof ClientboundLoginPacket || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundStartConfigurationPacket
                || packet instanceof ServerboundConfigurationAcknowledgedPacket
                || ExtraPackets.transfer(packet);
    }

    static boolean disconnect(Packet<?> packet) {
        return packet instanceof ClientboundDisconnectPacket;
    }

    static boolean extraEntity(Packet<?> packet) {
        return ExtraPackets.entity(packet);
    }
}

package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import org.objenesis.ObjenesisStd;

final class TestPackets {
    static Packet<?> create(Class<?> type, ObjenesisStd factory) {
        return (Packet<?>) factory.newInstance(type);
    }

    static Packet<?> disconnect(ObjenesisStd factory) {
        return factory.newInstance(ClientboundDisconnectPacket.class);
    }
}

package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import org.objenesis.ObjenesisStd;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
final class TestPackets {
    static Packet<?> create(Class<?> type, ObjenesisStd factory) {
        if (type == ServerboundCustomPayloadPacket.class) {
            return new ServerboundCustomPayloadPacket(ServerboundCustomPayloadPacket.BRAND,
                    new FriendlyByteBuf(Unpooled.buffer()).writeUtf("test"));
        }
        return (Packet<?>) factory.newInstance(type);
    }

    static Packet<?> disconnect(ObjenesisStd factory) {
        return factory.newInstance(ClientboundDisconnectPacket.class);
    }
}

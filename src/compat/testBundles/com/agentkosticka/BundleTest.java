package com.agentkosticka;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.PacketBundlePacker;
import net.minecraft.network.protocol.BundlerInfo;
import net.minecraft.network.protocol.game.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objenesis.ObjenesisStd;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BundleTest {
    @BeforeAll
    static void bootstrap() {
        PacketTest.bootstrap();
    }

    @Test
    void vanillaPackerConsumesDelimitersBeforeDelay() {
        // Calling handle() on a delimiter is a vanilla assertion failure. Exercise the real decoder.
        var delimiter = new ClientboundBundleDelimiterPacket();
        var info = BundlerInfo.<ClientGamePacketListener, ClientboundBundlePacket>createForPacket(
                GamePacketTypes.CLIENTBOUND_BUNDLE, ClientboundBundlePacket::new, delimiter);
        var handler = new DelayHandler(() -> true, System::nanoTime);
        var channel = new EmbeddedChannel(new PacketBundlePacker(info), handler);
        handler.configure(new Controls(false, true, true, false, false), null);
        var factory = new ObjenesisStd();
        var block = factory.newInstance(ClientboundBlockUpdatePacket.class);
        var time = factory.newInstance(ClientboundSetTimePacket.class);
        assertFalse(channel.writeInbound(delimiter, block, time, delimiter));
        handler.configure(Controls.OFF, null);
        ClientboundBundlePacket bundle = channel.readInbound();
        assertIterableEquals(List.of(time), bundle.subPackets());
        assertFalse(channel.finishAndReleaseAll());
    }
}

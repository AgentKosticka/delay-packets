package com.agentkosticka;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket;
import net.minecraft.network.protocol.game.ServerboundConfigurationAcknowledgedPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objenesis.ObjenesisStd;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationTest {
    @BeforeAll
    static void bootstrap() {
        PacketTest.bootstrap();
    }

    @Test
    void reconfigurationDrainsOnceAndBypassesNewTraffic() {
        var factory = new ObjenesisStd();
        DelayHandler handler = new DelayHandler(() -> true, System::nanoTime);
        EmbeddedChannel channel = new EmbeddedChannel(handler);
        handler.configure(new Controls(true, true, true, true, false), new Position(1, 2, 3, 0, 0));
        var incoming = factory.newInstance(ClientboundSetTimePacket.class);
        var outgoing = factory.newInstance(ServerboundPlayerActionPacket.class);
        var start = factory.newInstance(ClientboundStartConfigurationPacket.class);
        var ack = factory.newInstance(ServerboundConfigurationAcknowledgedPacket.class);
        assertFalse(channel.writeInbound(incoming));
        assertFalse(channel.writeOutbound(outgoing));
        assertTrue(channel.writeInbound(start));
        assertSame(incoming, channel.readInbound());
        assertSame(start, channel.readInbound());
        assertSame(outgoing, channel.readOutbound());
        assertTrue(handler.resetRequested());
        assertNull(handler.position());
        assertTrue(channel.writeOutbound(ack));
        assertSame(ack, channel.readOutbound());
        assertFalse(channel.finishAndReleaseAll());
    }
}

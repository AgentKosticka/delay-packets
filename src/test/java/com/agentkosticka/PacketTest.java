package com.agentkosticka;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objenesis.ObjenesisStd;

import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

class PacketTest {
    private static final ObjenesisStd FACTORY = new ObjenesisStd();
    private static final Controls HOLD = new Controls(true, true, false, false, false);
    private static final Controls TIMED = new Controls(false, false, false, false, true);
    private static final Position START = new Position(1, 2, 3, -725, 20);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static class Session {
        long time;
        boolean current = true;
        final DelayHandler handler = new DelayHandler(() -> current, () -> time);
        final EmbeddedChannel channel = new EmbeddedChannel(handler);
        Session(Controls state) {
            channel.freezeTime();
            handler.configure(state, START);
        }
        void advance(long nanos) {
            time += nanos;
            channel.advanceTimeBy(nanos, TimeUnit.NANOSECONDS);
            channel.runScheduledPendingTasks();
        }
        void finish() {
            handler.configure(Controls.OFF, null);
            assertFalse(channel.finishAndReleaseAll(), "unconsumed or duplicate packet");
        }
    }

    // Payloads are intentionally opaque. We test queue semantics, not Mojang's codecs.
    @Test
    void everyPacketClass() throws Exception {
        Path jar = Path.of(Packet.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        int tested = 0;
        try (JarFile game = new JarFile(jar.toFile())) {
            for (String file : game.stream().map(e -> e.getName())
                    .filter(n -> n.startsWith("net/minecraft/network/protocol/") && n.endsWith(".class")).sorted().toList()) {
                String name = file.substring(0, file.length() - 6).replace('/', '.');
                Class<?> type = Class.forName(name, false, Packet.class.getClassLoader());
                if (!Packet.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())) continue;
                Packet<?> packet = TestPackets.create(type, FACTORY);
                boolean inbound = type.getSimpleName().startsWith("Clientbound");
                boolean outbound = type.getSimpleName().startsWith("Serverbound");
                // Nested movement classes and neutral protocol packets use their enclosing type.
                if (!inbound && !outbound) {
                    inbound = !name.contains("Serverbound");
                    outbound = !name.contains("Clientbound");
                }
                boolean gameplay = name.contains(".game.") || name.contains(".common.") || name.contains(".ping.")
                        || name.contains(".cookie.");
                boolean bypass = !gameplay || name.endsWith("KeepAlivePacket") || name.endsWith("DisconnectPacket")
                        || name.endsWith("ClientboundLoginPacket") || name.endsWith("ClientboundRespawnPacket")
                        || name.endsWith("ClientboundTransferPacket")
                        || name.endsWith("StartConfigurationPacket") || name.endsWith("ConfigurationAcknowledgedPacket");
                if (inbound) {
                    Session s = new Session(HOLD);
                    s.current = gameplay;
                    assertEquals(bypass, s.channel.writeInbound(packet), name);
                    s.handler.configure(Controls.OFF, null);
                    assertSame(packet, s.channel.readInbound(), name);
                    s.finish();
                }
                if (inbound && !bypass) LossChecks.check(packet, FACTORY);
                if (outbound) {
                    Session s = new Session(HOLD);
                    s.current = gameplay;
                    var promise = s.channel.writeAndFlush(packet);
                    assertEquals(bypass, promise.isDone(), name);
                    s.handler.configure(Controls.OFF, null);
                    assertTrue(promise.isSuccess(), name);
                    assertSame(packet, s.channel.readOutbound(), name);
                    s.finish();
                    if (gameplay) {
                        Session delayed = new Session(TIMED);
                        var deferred = delayed.channel.writeAndFlush(packet);
                        delayed.advance(DelayHandler.DELAY - 1);
                        assertEquals(bypass, deferred.isDone(), name);
                        delayed.advance(1);
                        assertTrue(deferred.isSuccess(), name);
                        assertSame(packet, delayed.channel.readOutbound(), name);
                        delayed.finish();
                    }
                }
                if (gameplay && !(packet instanceof net.minecraft.network.protocol.BundleDelimiterPacket<?>)) {
                    checkDispatch(packet);
                }
                System.out.println("ROUTED " + name + (bypass ? " immediate" : " queued"));
                tested++;
            }
        }
        assertTrue(tested >= 150, "Incomplete packet inventory: " + tested);
    }

    // Check each concrete packet's real dispatch method with an inert listener.
    private void checkDispatch(Packet<?> packet) throws Exception {
        var handle = Arrays.stream(packet.getClass().getMethods())
                .filter(m -> m.getName().equals("handle") && !m.isBridge() && m.getParameterCount() == 1)
                .findFirst().orElseThrow();
        var calls = new ArrayList<Object>();
        var listener = Proxy.newProxyInstance(Packet.class.getClassLoader(), handle.getParameterTypes(),
                (proxy, method, args) -> {
                    calls.add(args[0]);
                    return null;
                });
        handle.invoke(packet, listener);
        assertEquals(1, calls.size(), packet.getClass().getName());
        assertSame(packet, calls.get(0));
    }

    @Test
    void orderedReplayAndIndependentDirections() {
        Session s = new Session(HOLD);
        var a = new ClientboundSetBorderLerpSizePacket(new net.minecraft.world.level.border.WorldBorder());
        var b = FACTORY.newInstance(ClientboundSetTimePacket.class);
        var c = FACTORY.newInstance(ServerboundPlayerActionPacket.class);
        var d = FACTORY.newInstance(ServerboundChatPacket.class);
        assertFalse(s.channel.writeInbound(a, b));
        assertFalse(s.channel.writeOutbound(c, d));
        s.handler.configure(new Controls(true, false, false, false, false), START);
        assertSame(a, s.channel.readInbound());
        assertSame(b, s.channel.readInbound());
        assertNull(s.channel.readOutbound());
        s.handler.configure(HOLD, START);
        assertNull(s.channel.readInbound());
        s.handler.configure(Controls.OFF, null);
        assertSame(c, s.channel.readOutbound());
        assertSame(d, s.channel.readOutbound());
        s.finish();
    }

    @Test
    void timedMovementAndManualHoldDoNotDuplicate() {
        Session s = new Session(TIMED);
        var a = Movement.pos(7, 9, 11);
        var b = Movement.rot(-900, 45);
        var first = s.channel.writeAndFlush(a);
        s.advance(DelayHandler.DELAY / 2);
        var second = s.channel.writeAndFlush(b);
        s.advance(DelayHandler.DELAY / 2 - 1);
        assertFalse(first.isDone());
        assertEquals(START, s.handler.position());
        s.advance(1);
        assertTrue(first.isSuccess());
        assertSame(a, s.channel.readOutbound());
        assertEquals(new Position(7, 9, 11, -725, 20), s.handler.position());
        s.handler.configure(new Controls(true, false, false, false, true), START);
        s.advance(DelayHandler.DELAY);
        assertFalse(second.isDone());
        s.handler.configure(TIMED, START);
        assertSame(b, s.channel.readOutbound());
        assertEquals(new Position(7, 9, 11, -900, 45), s.handler.position());
        s.finish();
    }

    @Test
    void bundleFilterDecidesAtArrival() {
        var block = FACTORY.newInstance(ClientboundBlockUpdatePacket.class);
        var entity = FACTORY.newInstance(ClientboundRotateHeadPacket.class);
        var time = FACTORY.newInstance(ClientboundSetTimePacket.class);
        Session s = new Session(new Controls(false, true, true, false, false));
        s.channel.writeInbound(block, new ClientboundBundlePacket(List.of(block, entity, time)));
        s.handler.configure(new Controls(false, false, false, true, false), null);
        ClientboundBundlePacket bundle = s.channel.readInbound();
        assertIterableEquals(List.of(entity, time), bundle.subPackets());
        assertFalse(s.channel.writeInbound(entity));
        assertTrue(s.channel.writeInbound(block));
        assertSame(block, s.channel.readInbound());
        s.finish();
    }

    @Test
    void disconnectBeforeInstallationAndCancelledWrite() {
        var unattached = new DelayHandler(() -> true, System::nanoTime);
        unattached.configure(HOLD, START);
        assertTrue(unattached.resetRequested());

        Session s = new Session(HOLD);
        var packet = FACTORY.newInstance(ServerboundPlayerActionPacket.class);
        var promise = s.channel.writeAndFlush(packet);
        assertTrue(promise.cancel(false));
        s.finish();
    }

    @Test
    void closeAndListenerChangeNeverReplay() {
        for (boolean close : List.of(true, false)) {
            Session s = new Session(TIMED);
            var pending = s.channel.writeAndFlush(FACTORY.newInstance(ServerboundPlayerActionPacket.class));
            if (close) s.channel.close();
            else s.current = false;
            s.advance(DelayHandler.DELAY);
            assertTrue(pending.isDone());
            assertFalse(pending.isSuccess());
            assertNull(s.handler.position());
            s.finish();
        }
    }

    @Test
    void disconnectDropsTrafficWhileRespawnDrainsBeforeChangingWorld() {
        var disconnect = TestPackets.disconnect(FACTORY);
        var respawn = FACTORY.newInstance(ClientboundRespawnPacket.class);
        var update = FACTORY.newInstance(ClientboundSetTimePacket.class);
        var swing = FACTORY.newInstance(ServerboundPlayerActionPacket.class);
        for (boolean closing : List.of(true, false)) {
            Session s = new Session(HOLD);
            var pending = s.channel.writeAndFlush(swing);
            s.channel.writeInbound(update);
            s.channel.writeInbound(closing ? disconnect : respawn);
            assertTrue(pending.isDone());
            assertEquals(!closing, pending.isSuccess());
            if (!closing) {
                assertSame(update, s.channel.readInbound());
                assertSame(swing, s.channel.readOutbound());
            }
            assertSame(closing ? disconnect : respawn, s.channel.readInbound());
            s.finish();
        }
    }

    @Test
    void outgoingQueueFlushesWhenTimedKeyReleasedEarly() {
        Session s = new Session(TIMED);
        var packet = FACTORY.newInstance(ServerboundPlayerActionPacket.class);
        var pending = s.channel.writeAndFlush(packet);
        s.handler.configure(Controls.OFF, null);
        assertTrue(pending.isSuccess());
        assertSame(packet, s.channel.readOutbound());
        s.advance(DelayHandler.DELAY);
        s.finish();
    }

    @Test
    void outgoingOverflowReleasesBothQueuesAndDoesNotRearm() {
        Session s = new Session(HOLD);
        var incoming = FACTORY.newInstance(ClientboundSetTimePacket.class);
        assertFalse(s.channel.writeInbound(incoming));
        var pending = new ArrayList<io.netty.channel.ChannelFuture>();
        var moves = new ArrayList<ServerboundMovePlayerPacket>();
        for (int i = 0; i <= DelayHandler.CAPACITY; i++) {
            var move = Movement.pos(i, 2, 3);
            moves.add(move);
            var result = s.channel.writeAndFlush(move);
            pending.add(result);
            if (i < DelayHandler.CAPACITY) assertFalse(result.isDone());
        }
        assertTrue(s.handler.resetRequested());
        assertNull(s.handler.position());
        assertSame(incoming, s.channel.readInbound());
        for (int i = 0; i < moves.size(); i++) {
            assertTrue(pending.get(i).isSuccess());
            assertSame(moves.get(i), s.channel.readOutbound());
        }
        s.handler.configure(HOLD, START);
        assertTrue(s.channel.writeInbound(incoming));
        assertSame(incoming, s.channel.readInbound());
        s.advance(TimeUnit.MINUTES.toNanos(1));
        s.finish();
    }

    @Test
    void outgoingFramesAdvanceOnlyWhenTheirPacketIsReleased() {
        var firstFrame = frame(); var secondFrame = frame(); var cancelledFrame = frame();
        Session s = new Session(TIMED);
        var first = Movement.pos(4, 5, 6);
        var cancelled = Movement.pos(8, 8, 8);
        var second = Movement.pos(9, 10, 11);
        s.handler.capture(first, firstFrame); s.channel.writeAndFlush(first);
        s.advance(TimeUnit.MILLISECONDS.toNanos(200));
        s.handler.capture(cancelled, cancelledFrame); var abandoned = s.channel.writeAndFlush(cancelled);
        s.handler.capture(second, secondFrame); s.channel.writeAndFlush(second);
        assertTrue(abandoned.cancel(false));
        assertEquals(START, s.handler.sent().position());
        assertNull(s.handler.sent().frame());
        s.advance(TimeUnit.MILLISECONDS.toNanos(800));
        assertSame(first, s.channel.readOutbound());
        assertSame(firstFrame, s.handler.sent().frame());
        assertEquals(4, s.handler.sent().position().x());
        s.advance(TimeUnit.MILLISECONDS.toNanos(200));
        assertSame(second, s.channel.readOutbound());
        assertSame(secondFrame, s.handler.sent().frame());
        assertEquals(9, s.handler.sent().position().x());
        assertNull(s.channel.readOutbound());
        s.finish();
    }

    private static GhostFrame frame() {
        return new GhostFrame() {
            public long estimatedBytes() { return 16_384; }
            public boolean valid() { return true; }
            public void apply(net.minecraft.client.player.RemotePlayer model) { }
        };
    }

    @Test
    void manualHoldDoesNotExpireAndDirectionsAreIndependent() {
        Session s = new Session(HOLD);
        var first = Movement.rot(-721, 4);
        var second = Movement.pos(4, 5, 6);
        var pendingFirst = s.channel.writeAndFlush(first);
        var update = FACTORY.newInstance(ClientboundSetTimePacket.class);
        assertFalse(s.channel.writeInbound(update));
        s.advance(TimeUnit.SECONDS.toNanos(35));
        var pendingSecond = s.channel.writeAndFlush(second);
        assertFalse(pendingFirst.isDone());
        assertFalse(s.handler.resetRequested());
        s.handler.configure(new Controls(true, false, false, false, false), START);
        assertSame(update, s.channel.readInbound());
        s.advance(TimeUnit.MINUTES.toNanos(5));
        assertFalse(pendingFirst.isDone());
        assertFalse(pendingSecond.isDone());
        assertFalse(s.handler.resetRequested());
        s.handler.configure(Controls.OFF, null);
        assertTrue(pendingFirst.isSuccess());
        assertTrue(pendingSecond.isSuccess());
        assertSame(first, s.channel.readOutbound());
        assertSame(second, s.channel.readOutbound());
        assertNull(s.channel.readOutbound());
        s.finish();
    }

    @Test
    void incomingOverflowFailsOpenAfterLongHold() {
        Session s = new Session(HOLD);
        var packet = FACTORY.newInstance(ClientboundSetTimePacket.class);
        s.channel.writeInbound(packet);
        s.advance(TimeUnit.MINUTES.toNanos(1));
        assertFalse(s.handler.resetRequested());
        for (int i = 1; i <= DelayHandler.CAPACITY; i++) s.channel.writeInbound(packet);
        assertTrue(s.handler.resetRequested());
        for (int i = 0; i <= DelayHandler.CAPACITY; i++) assertSame(packet, s.channel.readInbound());
        assertNull(s.channel.readInbound());
        s.finish();
    }
}

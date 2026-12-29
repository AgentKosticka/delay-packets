package com.agentkosticka;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objenesis.ObjenesisStd;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class NetworkSimulationTest {
    private static final ObjenesisStd FACTORY = new ObjenesisStd();
    private static Controls simulation(int outMs, int inMs, double outPercent, double inPercent) {
        return new Controls(false, false, false, false, false, new NetworkProfile(outMs, inMs, outPercent, inPercent));
    }

    private static class Session {
        long now;
        boolean current = true;
        final ArrayDeque<Double> draws = new ArrayDeque<>();
        final DelayHandler handler = new DelayHandler(() -> current, () -> now, draws::removeFirst);
        final EmbeddedChannel channel = new EmbeddedChannel(handler);
        Session(Controls start) { channel.freezeTime(); use(start); }
        void use(Controls next) { handler.configure(next, null); }
        void ms(int amount) {
            now += TimeUnit.MILLISECONDS.toNanos(amount);
            channel.advanceTimeBy(amount, TimeUnit.MILLISECONDS);
            channel.runScheduledPendingTasks();
        }
        void done() {
            use(Controls.OFF);
            assertTrue(draws.isEmpty(), "unused RNG draw");
            assertFalse(channel.finishAndReleaseAll(), "duplicate or unexpected packet");
        }
    }

    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    private static ClientboundSetExperiencePacket in() { return new ClientboundSetExperiencePacket(0, 0, 0); }
    private static ServerboundPlayerActionPacket out() { return FACTORY.newInstance(ServerboundPlayerActionPacket.class); }

    @Test void distinctOneWayDelaysAndFifo() {
        var s = new Session(simulation(125, 300, 0, 0));
        var a = in(); var b = in(); var x = out(); var y = out();
        assertFalse(s.channel.writeInbound(a)); var p = s.channel.writeAndFlush(x);
        s.ms(25); assertFalse(s.channel.writeInbound(b)); var q = s.channel.writeAndFlush(y);
        s.ms(99); assertFalse(p.isDone()); assertNull(s.channel.readInbound());
        s.ms(1); assertTrue(p.isSuccess()); assertSame(x, s.channel.readOutbound());
        s.ms(25); assertTrue(q.isSuccess()); assertSame(y, s.channel.readOutbound());
        s.ms(149); assertNull(s.channel.readInbound());
        s.ms(1); assertSame(a, s.channel.readInbound()); assertNull(s.channel.readInbound());
        s.ms(25); assertSame(b, s.channel.readInbound()); s.done();
    }

    @Test void old512LimitWouldOverflowDuringFirstHalfSecondOfBurst() {
        var s = new Session(simulation(5000, 5000, 0, 0));
        var inbound = new ArrayDeque<Object>();
        var outbound = new ArrayDeque<Object>();
        for (int tick = 0; tick < 600; tick++) {
            for (int i = 0; i < 80; i++) {
                var a = in(); inbound.add(a); s.channel.writeInbound(a);
            }
            var b = out(); outbound.add(b); s.channel.writeAndFlush(b);
            s.ms(50);
            for (Object message; (message = s.channel.readInbound()) != null;) assertSame(inbound.removeFirst(), message);
            for (Object message; (message = s.channel.readOutbound()) != null;) assertSame(outbound.removeFirst(), message);
            assertFalse(s.handler.resetRequested(), "reset at tick " + tick);
            assertTrue(inbound.size() <= 8000, "backlog grew over 5 seconds");
        }
        s.ms(5000);
        while (!inbound.isEmpty()) assertSame(inbound.removeFirst(), s.channel.readInbound());
        while (!outbound.isEmpty()) assertSame(outbound.removeFirst(), s.channel.readOutbound());
        s.done();
    }

    @Test void sampledTwoPercentLossRetransmitsAndDoesNotReorder() {
        var s = new Session(simulation(0, 0, 2, 2));
        var inExpected = new ArrayList<Object>(); var outExpected = new ArrayList<Object>();
        for (int i = 0; i < 100; i++) {
            double draw = i % 50 == 0 ? 1 : 50;
            var a = in(); var b = out();
            s.draws.add(draw); if (draw < 2) s.draws.add(50d); s.channel.writeInbound(a); inExpected.add(a);
            s.draws.add(draw); if (draw < 2) s.draws.add(50d); s.channel.writeAndFlush(b); outExpected.add(b);
        }
        s.ms(199); assertNull(s.channel.readInbound()); assertNull(s.channel.readOutbound());
        s.ms(1);
        for (int i = 0; i < 100; i++) { assertSame(inExpected.get(i), s.channel.readInbound()); assertSame(outExpected.get(i), s.channel.readOutbound()); }
        s.done();
    }

    @Test void directionWithRetransmissionDoesNotDelayOtherDirection() {
        var s = new Session(simulation(0, 0, 2, 0));
        s.draws.add(1d); s.draws.add(1d); s.draws.add(20d);
        var a = in(); var x = out();
        var p = s.channel.writeAndFlush(x);
        assertTrue(s.channel.writeInbound(a)); assertSame(a, s.channel.readInbound());
        s.ms(399); assertFalse(p.isDone()); s.ms(1); assertTrue(p.isSuccess()); assertSame(x, s.channel.readOutbound());
        s.done();
    }

    @Test void totalLossWaitsForRetryBudgetAndFailsOpenWithoutDiscarding() {
        var s = new Session(simulation(0, 0, 100, 100));
        var a = in(); var x = out();
        s.channel.writeInbound(a); var p = s.channel.writeAndFlush(x);
        s.ms(4999); assertFalse(p.isDone()); assertFalse(s.handler.resetRequested());
        s.ms(1); assertTrue(s.handler.safetyTripped()); assertSame(a,s.channel.readInbound()); assertSame(x,s.channel.readOutbound());
        s.done();
    }

    @Test void disablingLossReleasesPendingMessagesAndCancelsRetry() {
        var s = new Session(simulation(0, 0, 100, 100));
        var a = in(); var x = out(); s.channel.writeInbound(a); s.channel.writeAndFlush(x);
        s.use(Controls.OFF); assertSame(a,s.channel.readInbound()); assertSame(x,s.channel.readOutbound());
        s.ms(10_000); assertFalse(s.handler.resetRequested()); s.done();
    }

    @Test void independentCountLimitsZeroAndFlush() {
        var limits = new BufferLimits(2, 0, 0, 0);
        var s = new Session(new Controls(false,false,false,false,false,new NetworkProfile(5000,5000,0,0,limits)));
        var a = in(); var x = out();
        for (int i=0;i<BufferLimits.DEFAULT_MESSAGES+1;i++) s.channel.writeInbound(a);
        assertFalse(s.handler.resetRequested(), "0 must disable the default incoming count limit");
        s.channel.writeAndFlush(x); s.channel.writeAndFlush(x);
        assertFalse(s.handler.resetRequested());
        s.channel.writeAndFlush(x);
        assertTrue(s.handler.safetyTripped());
        assertTrue(s.handler.resetReason().contains("Outgoing message limit (2)"));
        for(int i=0;i<BufferLimits.DEFAULT_MESSAGES+1;i++) assertSame(a,s.channel.readInbound());
        for(int i=0;i<3;i++) assertSame(x,s.channel.readOutbound()); s.done();
    }

    @Test void independentMemoryBudgets() {
        var limits = new BufferLimits(0,0,0,1);
        var s = new Session(new Controls(false,false,false,false,false,new NetworkProfile(5000,5000,0,0,limits)));
        var a=in(); var x=out();
        for (int i=0;i<1100;i++) s.channel.writeAndFlush(x);
        assertFalse(s.handler.resetRequested(),"outgoing budget disabled");
        for (int i=0;i<1025;i++) s.channel.writeInbound(a);
        assertTrue(s.handler.safetyTripped());
        assertTrue(s.handler.resetReason().contains("Incoming memory budget (1 MiB)"));
        for(int i=0;i<1100;i++) assertSame(x,s.channel.readOutbound());
        for(int i=0;i<1025;i++) assertSame(a,s.channel.readInbound()); s.done();
    }

    @Test void noUserLimitsStillHaveEmergencyGuards() {
        var limits = new BufferLimits(0,0,0,0);
        assertNull(limits.exceeded(true, 1, 1));
        assertTrue(limits.exceeded(false, BufferLimits.HARD_MESSAGES+1, 1).contains("emergency message limit"));
        assertTrue(limits.exceeded(true, 1, BufferLimits.HARD_BYTES+1).contains("emergency memory limit"));
    }

    @Test void configuredLimitsPersistSeparately(@TempDir Path temp) throws Exception {
        Path f=temp.resolve("dp-data.json"); Files.writeString(f,"{}");
        var s=Settings.load(f); assertEquals(BufferLimits.DEFAULT,s.network().buffers());
        s.outgoingMessageLimit=0; s.incomingMessageLimit=900;
        s.outgoingMemoryMiB=13; s.incomingMemoryMiB=0;
        s.networkEnabled=false; s.save(f);
        assertEquals(new BufferLimits(0,900,13,0),Settings.load(f).network().buffers());
    }

    @Test void oldConfigAndRoundTrip(@TempDir Path temp) throws Exception {
        Path f = temp.resolve("dp-data.json"); Files.writeString(f, "{\"showClone\":false}");
        var s = Settings.load(f); assertEquals(NetworkProfile.NONE,s.network()); assertFalse(s.showClone);
        s.outgoingDelayMs=321;s.incomingDelayMs=54;s.outgoingLossPercent=1.75;s.incomingLossPercent=20;s.networkEnabled=false;
        s.save(f);s=Settings.load(f);assertEquals(NetworkProfile.NONE,s.network());s.networkEnabled=true;
        assertEquals(new NetworkProfile(321,54,1.75,20),s.network());
    }
}

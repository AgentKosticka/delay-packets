package com.agentkosticka;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ScheduledFuture;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import java.nio.channels.ClosedChannelException;
import java.util.ArrayDeque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;

final class DelayHandler extends ChannelDuplexHandler {
    static final int CAPACITY = BufferLimits.DEFAULT_MESSAGES;
    static final long DELAY = TimeUnit.SECONDS.toNanos(1);
    static final long MAX_HOLD = TimeUnit.SECONDS.toNanos(15);
    static final long RETRY = TimeUnit.MILLISECONDS.toNanos(200);
    static final int RETRIES = 25;

    private record Write(Packet<?> packet, ChannelPromise promise, long arrival, long retry, long cost) {}
    private record Read(Packet<?> packet, long arrival, long retry, long cost) {}

    private final BooleanSupplier current;
    private final LongSupplier clock;
    private final DoubleSupplier randomPercent;
    private final ArrayDeque<Write> outgoing = new ArrayDeque<>();
    private final ArrayDeque<Read> incoming = new ArrayDeque<>();
    private ChannelHandlerContext context;
    private Controls controls = Controls.OFF;
    private ScheduledFuture<?> outgoingTimer, incomingTimer, watchdog;
    private boolean closed;
    private long outCost, inCost;
    private volatile Position position;
    private volatile long swingAt = Long.MIN_VALUE;
    private volatile boolean reset, safetyTripped;
    private volatile String resetReason = "Connection changed";

    DelayHandler(BooleanSupplier current, LongSupplier clock) {
        this(current, clock, () -> ThreadLocalRandom.current().nextDouble(100));
    }

    DelayHandler(BooleanSupplier current, LongSupplier clock, DoubleSupplier randomPercent) {
        this.current = current;
        this.clock = clock;
        this.randomPercent = randomPercent;
    }

    private volatile java.util.List<Packet<?>> pending = java.util.List.of();
    private volatile int pendingCount;
    private long incomingGeneration;
    private long publishedGeneration = -1;

    void publishPending() {
        pendingCount = incoming.size();
        if (publishedGeneration == incomingGeneration) return;
        // A prefix cannot reconstruct relative movement once a long hold outgrows it.
        // The queue's emergency count/heap limits also bound this reference-only snapshot.
        pending = incoming.stream().map(Read::packet)
                .filter(p -> p instanceof ClientboundBundlePacket || PacketRules.entity(p) || PacketRules.block(p))
                .toList();
        publishedGeneration = incomingGeneration;
    }

    void clearPendingSnapshot() { pending = java.util.List.of(); publishedGeneration = -1; }
    java.util.List<Packet<?>> pendingSnapshot() { return pending; }
    int pendingCount() { return pendingCount; }

    Position position() { return position; }
    long swingAt() { return swingAt; }
    boolean resetRequested() { return reset; }
    boolean safetyTripped() { return safetyTripped; }
    String resetReason() { return resetReason; }

    @Override public void handlerAdded(ChannelHandlerContext ctx) { context = ctx; }

    // Approximate decoded heap pressure, not packet count alone. Chunks, NBT and
    // bundles consume much more than movement messages.
    static long cost(Packet<?> packet) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            long cost = 1024;
            if (bundle.subPackets() != null) for (Packet<?> child : bundle.subPackets())
                cost = Math.min(BufferLimits.HARD_BYTES + 1, cost + cost(child));
            return cost;
        }
        long known = ExtraPackets.retainedBytes(packet);
        if (known >= 0) return known;
        String name = packet.getClass().getSimpleName();
        if (name.contains("ChunkWithLight")) return 512 * 1024;
        if (name.contains("LightUpdate") || name.contains("CustomPayload")
                || name.contains("BlockEntityData") || name.contains("ContainerSetContent")
                || name.contains("RegistryData") || name.contains("TagQuery")
                || name.contains("ChunksBiomes")) return 64 * 1024;
        return 1024;
    }

    private long retries(double percent) {
        int count = 0;
        while (count < RETRIES && NetworkProfile.lose(percent, randomPercent)) count++;
        return count == RETRIES ? -count * RETRY : count * RETRY;
    }

    void configure(Controls next, Position start) {
        if (closed || reset) return;
        if (context == null || !context.channel().isActive() || !current.getAsBoolean()) {
            closeQueues();
            return;
        }
        Controls before = controls;
        controls = next;
        if (!before.trackingPlayerGhost() && next.trackingPlayerGhost()) position = start;
        if (before.holdOut() != next.holdOut() || before.network().outgoingNanos(before.timed())
                != next.network().outgoingNanos(next.timed())
                || before.network().outgoingLossPercent() != next.network().outgoingLossPercent()) drainOutgoing();
        if (before.holdIn() != next.holdIn() || before.network().incomingDelayMs() != next.network().incomingDelayMs()
                || before.network().incomingLossPercent() != next.network().incomingLossPercent()) drainIncoming();
        if (closed) return;
        String exceeded = next.network().buffers().exceeded(true, incoming.size(), inCost);
        if (exceeded == null) exceeded = next.network().buffers().exceeded(false, outgoing.size(), outCost);
        if (exceeded != null) { tripSafety(exceeded); return; }
        if (!next.trackingPlayerGhost()) position = null;
        if (!next.holdIn() && !next.holdOut()) cancelWatchdog();
        else if (watchdog == null) watchdog = context.executor().schedule(
                () -> tripSafety("15 s manual hold limit reached"), MAX_HOLD, TimeUnit.NANOSECONDS);
    }

    @Override public void channelRead(ChannelHandlerContext ctx, Object message) {
        if (!(message instanceof Packet<?> packet) || !active()) {
            ctx.fireChannelRead(message); return;
        }
        if (Protocol.disconnect(packet)) closeQueues();
        else if (Protocol.boundary(packet)) releaseAndReset("Play protocol changed");
        else if (!Protocol.immediate(packet)) {
            Packet<?> filtered = PacketRules.filter(packet, controls);
            if (filtered == null) { ReferenceCountUtil.release(packet); return; }
            long retry = retries(controls.network().incomingLossPercent());
            if (controls.holdIn() || controls.network().incomingDelayMs() > 0 || retry != 0 || !incoming.isEmpty()) {
                long cost = cost(filtered);
                String exceeded = controls.network().buffers().exceeded(true, incoming.size() + 1, inCost + cost);
                if (exceeded == null) {
                    incoming.addLast(new Read(filtered, clock.getAsLong(), retry, cost)); inCost += cost; incomingGeneration++;
                    if (!controls.holdIn() && incomingTimer == null) drainIncoming();
                    return;
                }
                tripSafety(exceeded);
            }
            message = filtered;
        }
        ctx.fireChannelRead(message);
    }

    @Override public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        if (message instanceof Packet<?> packet && active()) {
            if (Protocol.boundary(packet)) releaseAndReset("Play protocol changed");
            else if (!Protocol.immediate(packet)) {
                long retry = retries(controls.network().outgoingLossPercent());
                if (controls.delaying() || retry != 0 || !outgoing.isEmpty()) {
                    long cost = cost(packet);
                    String exceeded = controls.network().buffers().exceeded(false, outgoing.size() + 1, outCost + cost);
                    if (exceeded == null) {
                        outgoing.addLast(new Write(packet, promise, clock.getAsLong(), retry, cost)); outCost += cost;
                        if (!controls.holdOut() && outgoingTimer == null) drainOutgoing();
                        return;
                    }
                    tripSafety(exceeded);
                }
            }
        }
        if (position != null && message instanceof ServerboundMovePlayerPacket move && !promise.isCancelled())
            position = position.moved(move);
        ctx.write(message, promise);
    }

    private boolean active() {
        if (closed || !controls.active()) return false;
        if (current.getAsBoolean()) return true;
        closeQueues(); return false;
    }

    private boolean usable() {
        if (current.getAsBoolean() && context.channel().isActive()) return true;
        closeQueues(); return false;
    }

    private void drainOutgoing() {
        if (outgoingTimer != null) outgoingTimer.cancel(false);
        outgoingTimer = null;
        if (controls.holdOut()) return;
        long delay = controls.network().outgoingNanos(controls.timed());
        boolean wrote = false;
        while (!outgoing.isEmpty() && usable()) {
            Write head = outgoing.getFirst();
            long left = delay + (controls.network().outgoingLossPercent() > 0 ? Math.abs(head.retry()) : 0)
                    - (clock.getAsLong() - head.arrival());
            if (left > 0) {
                outgoingTimer = context.executor().schedule(this::drainOutgoing, left, TimeUnit.NANOSECONDS);
                break;
            }
            if (head.retry() < 0 && controls.network().outgoingLossPercent() > 0) {
                tripSafety("Outgoing retransmission limit reached"); return;
            }
            Write write = outgoing.removeFirst(); outCost -= write.cost();
            if (write.promise().isCancelled()) { ReferenceCountUtil.release(write.packet()); continue; }
            if (position != null && write.packet() instanceof ServerboundMovePlayerPacket move) position = position.moved(move);
            if (ExtraPackets.swing(write.packet())) swingAt = clock.getAsLong();
            context.write(write.packet(), write.promise()); wrote = true;
        }
        if (wrote && !closed) context.flush();
    }

    private void drainIncoming() {
        if (incomingTimer != null) incomingTimer.cancel(false);
        incomingTimer = null;
        if (controls.holdIn()) return;
        long delay = controls.network().incomingNanos();
        boolean read = false;
        while (!incoming.isEmpty() && usable()) {
            Read head = incoming.getFirst();
            long left = delay + (controls.network().incomingLossPercent() > 0 ? Math.abs(head.retry()) : 0)
                    - (clock.getAsLong() - head.arrival());
            if (left > 0) {
                incomingTimer = context.executor().schedule(this::drainIncoming, left, TimeUnit.NANOSECONDS);
                break;
            }
            if (head.retry() < 0 && controls.network().incomingLossPercent() > 0) {
                tripSafety("Incoming retransmission limit reached"); return;
            }
            Read item = incoming.removeFirst(); inCost -= item.cost(); incomingGeneration++;
            context.fireChannelRead(item.packet()); read = true;
        }
        if (read && !closed) context.fireChannelReadComplete();
    }

    private void cancelWatchdog() {
        if (watchdog != null) watchdog.cancel(false);
        watchdog = null;
    }

    private void tripSafety(String reason) { safetyTripped = true; releaseAndReset(reason); }

    private void releaseAndReset(String reason) {
        controls = Controls.OFF; resetReason = reason; reset = true; cancelWatchdog();
        drainOutgoing(); drainIncoming(); position = null;
    }

    private void closeQueues() {
        closed = true; reset = true; controls = Controls.OFF; position = null; cancelWatchdog();
        if (outgoingTimer != null) outgoingTimer.cancel(false);
        if (incomingTimer != null) incomingTimer.cancel(false);
        outgoingTimer = incomingTimer = null;
        while (!incoming.isEmpty()) ReferenceCountUtil.release(incoming.removeFirst().packet());
        while (!outgoing.isEmpty()) {
            Write write = outgoing.removeFirst();
            ReferenceCountUtil.release(write.packet()); write.promise().tryFailure(new ClosedChannelException());
        }
        outCost = inCost = 0;
        pendingCount = 0; clearPendingSnapshot(); incomingGeneration++;
    }

    @Override public void channelInactive(ChannelHandlerContext ctx) { closeQueues(); ctx.fireChannelInactive(); }
    @Override public void handlerRemoved(ChannelHandlerContext ctx) { closeQueues(); }
}

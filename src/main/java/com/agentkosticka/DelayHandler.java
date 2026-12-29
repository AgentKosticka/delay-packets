package com.agentkosticka;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ScheduledFuture;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.nio.channels.ClosedChannelException;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * One handler per play listener. Only the channel's event loop touches the queues.
 * Forward through the context (not the channel) to resume the original pipeline exactly once.
 */
final class DelayHandler extends ChannelDuplexHandler {
    static final int CAPACITY = 512;
    static final long DELAY = TimeUnit.SECONDS.toNanos(1);
    static final long MAX_HOLD = TimeUnit.SECONDS.toNanos(15);

    private record Write(Packet<?> packet, ChannelPromise promise, long deadline) {}

    private final BooleanSupplier current;
    private final LongSupplier clock;
    private final ArrayDeque<Write> outgoing = new ArrayDeque<>();
    private final ArrayDeque<Packet<?>> incoming = new ArrayDeque<>();
    private ChannelHandlerContext context;
    private Controls controls = Controls.OFF;
    private ScheduledFuture<?> timer;
    private ScheduledFuture<?> watchdog;
    private boolean closed;
    private volatile Position position;
    private volatile boolean reset;

    DelayHandler(BooleanSupplier current, LongSupplier clock) {
        this.current = current;
        this.clock = clock;
    }

    Position position() {
        return position;
    }

    boolean resetRequested() {
        return reset;
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        context = ctx;
    }

    void configure(Controls next, Position start) {
        if (closed || reset) return;
        // A disconnect can win the race with installation on the event loop.
        if (context == null || !context.channel().isActive() || !current.getAsBoolean()) {
            closeQueues();
            return;
        }
        Controls before = controls;
        controls = next;
        if (!before.delaying() && next.delaying()) position = start;
        if (!next.holdOut()) drainOutgoing(!next.timed());
        if (before.holdIn() && !next.holdIn()) drainIncoming();
        if (closed) return;
        if (!next.delaying()) position = null;
        if (!next.holdIn() && !next.holdOut()) {
            cancelWatchdog();
        } else if (watchdog == null) {
            watchdog = context.executor().schedule(this::releaseAndReset, MAX_HOLD, TimeUnit.NANOSECONDS);
        }
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) {
        if (!(message instanceof Packet<?> packet) || !active()) {
            ctx.fireChannelRead(message);
            return;
        }
        if (PacketRules.disconnect(packet)) {
            closeQueues();
        } else if (PacketRules.boundary(packet)) {
            releaseAndReset();
        } else if (!PacketRules.immediate(packet)) {
            Packet<?> filtered = PacketRules.filter(packet, controls);
            if (filtered == null) {
                ReferenceCountUtil.release(packet);
                return;
            }
            if (controls.holdIn()) {
                if (incoming.size() < CAPACITY) {
                    incoming.addLast(filtered);
                    return;
                }
                releaseAndReset();
            }
            message = filtered;
        }
        ctx.fireChannelRead(message);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        if (message instanceof Packet<?> packet && active()) {
            if (PacketRules.boundary(packet)) {
                releaseAndReset();
            } else if (controls.delaying() && !PacketRules.immediate(packet)) {
                if (outgoing.size() < CAPACITY) {
                    outgoing.addLast(new Write(packet, promise, clock.getAsLong() + DELAY));
                    if (!controls.holdOut() && timer == null) schedule();
                    return;
                }
                releaseAndReset();
            }
        }
        ctx.write(message, promise);
    }

    private boolean active() {
        if (closed || controls.equals(Controls.OFF)) return false;
        if (current.getAsBoolean()) return true;
        closeQueues();
        return false;
    }

    private void schedule() {
        long left = outgoing.getFirst().deadline() - clock.getAsLong();
        timer = context.executor().schedule(() -> {
            timer = null;
            if (active() && !controls.holdOut()) drainOutgoing(false);
        }, Math.max(0, left), TimeUnit.NANOSECONDS);
    }

    private void drainOutgoing(boolean all) {
        if (timer != null) {
            timer.cancel(false);
            timer = null;
        }
        boolean wrote = false;
        while (!outgoing.isEmpty()) {
            if (!current.getAsBoolean() || !context.channel().isActive()) {
                closeQueues();
                return;
            }
            if (!all && outgoing.getFirst().deadline() - clock.getAsLong() > 0) {
                schedule();
                break;
            }
            Write write = outgoing.removeFirst();
            if (write.promise().isCancelled()) {
                ReferenceCountUtil.release(write.packet());
                continue;
            }
            if (position != null && write.packet() instanceof ServerboundMovePlayerPacket move) {
                position = position.moved(move);
            }
            context.write(write.packet(), write.promise());
            wrote = true;
        }
        if (wrote) context.flush();
    }

    private void drainIncoming() {
        if (incoming.isEmpty()) return;
        while (!incoming.isEmpty()) {
            if (!current.getAsBoolean() || !context.channel().isActive()) {
                closeQueues();
                return;
            }
            context.fireChannelRead(incoming.removeFirst());
        }
        context.fireChannelReadComplete();
    }

    private void cancelWatchdog() {
        if (watchdog != null) watchdog.cancel(false);
        watchdog = null;
    }

    private void releaseAndReset() {
        controls = Controls.OFF;
        reset = true;
        cancelWatchdog();
        drainOutgoing(true);
        drainIncoming();
        position = null;
    }

    private void closeQueues() {
        closed = true;
        reset = true;
        controls = Controls.OFF;
        position = null;
        cancelWatchdog();
        if (timer != null) timer.cancel(false);
        timer = null;
        while (!incoming.isEmpty()) ReferenceCountUtil.release(incoming.removeFirst());
        while (!outgoing.isEmpty()) {
            Write write = outgoing.removeFirst();
            ReferenceCountUtil.release(write.packet());
            write.promise().tryFailure(new ClosedChannelException());
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        closeQueues();
        ctx.fireChannelInactive();
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        closeQueues();
    }
}

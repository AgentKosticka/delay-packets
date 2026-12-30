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
    static final long RETRY = TimeUnit.MILLISECONDS.toNanos(200);
    static final int RETRIES = 25;

    record Sent(Position position, GhostFrame frame) {}
    private record Write(Packet<?> packet, ChannelPromise promise, long arrival, long retry, long cost, GhostFrame frame) {}
    private record Read(Packet<?> packet, long arrival, long retry, long cost) {}

    private final BooleanSupplier current;
    private final LongSupplier clock;
    private final DoubleSupplier randomPercent;
    private final ArrayDeque<Write> outgoing = new ArrayDeque<>();
    private final ArrayDeque<Read> incoming = new ArrayDeque<>();
    private ChannelHandlerContext context;
    private Controls controls = Controls.OFF;
    private ScheduledFuture<?> outgoingTimer, incomingTimer;
    private boolean closed;
    private long outCost, inCost;
    private volatile Sent sent;
    private final java.util.IdentityHashMap<Packet<?>, ArrayDeque<GhostFrame>> capturedFrames = new java.util.IdentityHashMap<>();
    private int capturedCount;
    private boolean ghostFramesEnabled = true;
    // A downstream handler is allowed to complete promises asynchronously or out of order.
    private static final class Receipt {
        final ServerboundMovePlayerPacket move;
        final ChannelPromise promise;
        GhostFrame frame;
        Receipt(ServerboundMovePlayerPacket move, GhostFrame frame, ChannelPromise promise) {
            this.move = move; this.frame = frame; this.promise = promise;
        }
        long bytes() { return 128L + (frame == null ? 0 : frame.estimatedBytes()); }
    }
    private final ArrayDeque<Receipt> receipts = new ArrayDeque<>();
    private long receiptCost;
    private final io.netty.channel.ChannelFutureListener completed = ignored -> {
        if (context.executor().inEventLoop()) commitReceipts();
        else context.executor().execute(this::commitReceipts);
    };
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

    /** One immutable FIFO cut. A client-thread reader trims only a prefix known to be applied. */
    private static final class PendingBatch {
        final long stamp;
        final java.util.List<Packet<?>> packets;
        private int lastOffset;
        private java.util.List<Packet<?>> suffix;
        PendingBatch(long stamp, java.util.List<Packet<?>> packets) {
            this.stamp = stamp; this.packets = this.suffix = packets;
        }
        // Client thread only.
        java.util.List<Packet<?>> after(long currentStamp) {
            long consumed = (currentStamp - stamp) / 2;
            if (consumed < 0 || consumed >= packets.size()) return java.util.List.of();
            int skip = (int) consumed;
            if (skip != lastOffset) { lastOffset = skip; suffix = packets.subList(skip, packets.size()); }
            return suffix;
        }
    }

    private volatile long dispatchStamp; // odd while a previewable read is being handed to vanilla
    private volatile PendingBatch pending = new PendingBatch(0, java.util.List.of());
    private volatile int pendingCount;
    private long incomingGeneration;
    private long publishedGeneration = -1;

    private static boolean previewable(Packet<?> packet) {
        return packet instanceof ClientboundBundlePacket || packet instanceof ClientboundTakeItemEntityPacket
                || PacketRules.entity(packet) || PacketRules.block(packet);
    }

    void publishPending() {
        pendingCount = incoming.size();
        if (publishedGeneration == incomingGeneration) return;
        // A prefix cannot reconstruct relative movement once a long hold outgrows it.
        pending = new PendingBatch(dispatchStamp,
                incoming.stream().map(Read::packet).filter(DelayHandler::previewable).toList());
        publishedGeneration = incomingGeneration;
    }

    void clearPendingSnapshot() { pending = new PendingBatch(dispatchStamp, java.util.List.of()); publishedGeneration = -1; }
    java.util.List<Packet<?>> pendingSnapshot() { return pending.packets; }
    int pendingCount() { return pendingCount; }

    /** Called on the game thread: only vanilla changes its entity codecs, on this same thread.
     * If its processor has outstanding work, or Netty raced the idle check, defer one frame
     * rather than decode any relative delta against a baseline from a different FIFO cut. */
    java.util.List<Packet<?>> alignedPending(BooleanSupplier vanillaReadsDrained) {
        PendingBatch batch = pending;
        long before = dispatchStamp;
        if ((before & 1) != 0 || !vanillaReadsDrained.getAsBoolean() || before != dispatchStamp) return null;
        return batch.after(before);
    }

    private void forwardRead(ChannelHandlerContext ctx, Object message) {
        if (message instanceof Packet<?> packet && previewable(packet)) {
            ++dispatchStamp;
            try { ctx.fireChannelRead(message); }
            finally { ++dispatchStamp; }
        } else ctx.fireChannelRead(message);
    }

    Position position() { Sent value = sent; return value == null ? null : value.position(); }
    Sent sent() { return sent; }

    // Only the small client-thread-to-Netty handoff lives outside the counted queue.
    synchronized void capture(Packet<?> packet, GhostFrame frame) {
        if (reset || !ghostFramesEnabled) return;
        if (capturedCount == 256) clearCaptured();
        capturedFrames.computeIfAbsent(packet, ignored -> new ArrayDeque<>()).addLast(frame);
        capturedCount++;
    }

    private synchronized GhostFrame takeFrame(Packet<?> packet) {
        ArrayDeque<GhostFrame> frames = capturedFrames.get(packet);
        if (frames == null) return null;
        GhostFrame frame = frames.removeFirst();
        capturedCount--;
        if (frames.isEmpty()) capturedFrames.remove(packet);
        return frame;
    }

    private synchronized void clearCaptured() { capturedFrames.clear(); capturedCount = 0; }

    /** Event-loop only. Hidden ghosts retain no queued visual snapshots or their estimated cost. */
    synchronized void setGhostFramesEnabled(boolean enabled, GhostFrame fresh) {
        if (closed || reset || ghostFramesEnabled == enabled) return;
        ghostFramesEnabled = enabled;
        if (sent != null) sent = new Sent(sent.position(), enabled ? fresh : null);
        if (enabled) return;
        for (Receipt receipt : receipts) if (receipt.frame != null) {
            receiptCost -= receipt.frame.estimatedBytes(); receipt.frame = null;
        }
        clearCaptured();
        for (int count = outgoing.size(); count > 0; count--) {
            Write item = outgoing.removeFirst();
            if (item.frame() != null) {
                long frameCost = item.frame().estimatedBytes();
                outCost -= frameCost;
                item = new Write(item.packet(), item.promise(), item.arrival(), item.retry(), item.cost() - frameCost, null);
            }
            outgoing.addLast(item);
        }
    }


    private void writeObserved(ChannelHandlerContext ctx, Object message, GhostFrame frame, ChannelPromise promise) {
        ServerboundMovePlayerPacket move = message instanceof ServerboundMovePlayerPacket m ? m : null;
        if (sent == null || (move == null && frame == null) || promise.isCancelled()) {
            ctx.write(message, promise); return;
        }
        // unvoid preserves error propagation for fire-and-forget vanilla writes.
        ChannelPromise checked = promise.unvoid();
        Receipt receipt = new Receipt(move, frame, checked);
        // Never allow an unresponsive downstream writer to turn a diagnostic into unbounded storage.
        // Losing the estimate does not change delivery, retry policies or the configured packet buffers.
        if (receipts.size() >= BufferLimits.HARD_MESSAGES || receiptCost + receipt.bytes() > BufferLimits.HARD_BYTES) {
            forgetReceipts(); sent = null; ctx.write(message, promise); return;
        }
        receipts.addLast(receipt); receiptCost += receipt.bytes();
        checked.addListener(completed);
        ctx.write(message, checked);
    }

    private void commitReceipts() {
        while (!receipts.isEmpty() && receipts.getFirst().promise.isDone()) {
            Receipt r = receipts.removeFirst(); receiptCost -= r.bytes();
            Sent before = sent;
            if (before == null || !r.promise.isSuccess()) continue;
            Position position = r.move == null ? before.position() : before.position().moved(r.move);
            sent = new Sent(position, r.frame == null ? before.frame() : r.frame);
        }
    }

    private void forgetReceipts() {
        while (!receipts.isEmpty()) receipts.removeFirst().promise.removeListener(completed);
        receiptCost = 0;
    }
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
        long known = ClientPlatform.retainedBytes(packet);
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
        configureFrame(next, start == null ? null : new Sent(start, null));
    }

    void configureFrame(Controls next, Sent start) {
        if (closed || reset) return;
        if (context == null || !context.channel().isActive() || !current.getAsBoolean()) {
            closeQueues();
            return;
        }
        Controls before = controls;
        controls = next;
        if (!before.trackingPlayerGhost() && next.trackingPlayerGhost()) sent = start;
        if (before.holdOut() != next.holdOut() || before.network().outgoingNanos(before.timed())
                != next.network().outgoingNanos(next.timed())
                || before.network().outgoingLossPercent() != next.network().outgoingLossPercent()) drainOutgoing();
        if (before.holdIn() != next.holdIn() || before.network().incomingDelayMs() != next.network().incomingDelayMs()
                || before.network().incomingLossPercent() != next.network().incomingLossPercent()) drainIncoming();
        if (closed) return;
        String exceeded = next.network().buffers().exceeded(true, incoming.size(), inCost);
        if (exceeded == null) exceeded = next.network().buffers().exceeded(false, outgoing.size(), outCost);
        if (exceeded != null) { tripSafety(exceeded); return; }
        if (!next.trackingPlayerGhost()) { sent = null; forgetReceipts(); }
    }

    @Override public void channelRead(ChannelHandlerContext ctx, Object message) {
        if (!(message instanceof Packet<?> packet) || !active()) {
            forwardRead(ctx, message); return;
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
        forwardRead(ctx, message);
    }

    @Override public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        GhostFrame frame = message instanceof Packet<?> packet ? takeFrame(packet) : null;
        if (message instanceof Packet<?> packet && active()) {
            if (Protocol.boundary(packet)) releaseAndReset("Play protocol changed");
            else if (!Protocol.immediate(packet)) {
                long retry = retries(controls.network().outgoingLossPercent());
                if (controls.delaying() || retry != 0 || !outgoing.isEmpty()) {
                    long cost = cost(packet) + (frame == null ? 0 : frame.estimatedBytes());
                    String exceeded = controls.network().buffers().exceeded(false, outgoing.size() + 1, outCost + cost);
                    if (exceeded == null) {
                        outgoing.addLast(new Write(packet, promise, clock.getAsLong(), retry, cost, frame)); outCost += cost;
                        if (!controls.holdOut() && outgoingTimer == null) drainOutgoing();
                        return;
                    }
                    tripSafety(exceeded);
                }
            }
        }
        writeObserved(ctx, message, frame, promise);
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
            writeObserved(context, write.packet(), write.frame(), write.promise()); wrote = true;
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
            forwardRead(context, item.packet()); read = true;
        }
        if (read && !closed) context.fireChannelReadComplete();
    }

    private void tripSafety(String reason) { safetyTripped = true; releaseAndReset(reason); }

    private void releaseAndReset(String reason) {
        controls = Controls.OFF; resetReason = reason; reset = true;
        sent = null; forgetReceipts(); drainOutgoing(); drainIncoming(); clearCaptured();
    }

    private void closeQueues() {
        closed = true; reset = true; controls = Controls.OFF; sent = null; forgetReceipts(); clearCaptured();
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

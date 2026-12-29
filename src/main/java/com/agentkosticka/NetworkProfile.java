package com.agentkosticka;

import java.util.concurrent.TimeUnit;
import java.util.function.DoubleSupplier;

record NetworkProfile(int outgoingDelayMs, int incomingDelayMs,
                      double outgoingLossPercent, double incomingLossPercent, BufferLimits buffers) {
    NetworkProfile(int out, int in, double outLoss, double inLoss) {
        this(out, in, outLoss, inLoss, BufferLimits.DEFAULT);
    }
    static final int MAX_DELAY_MS = 5_000;
    static final NetworkProfile NONE = new NetworkProfile(0, 0, 0, 0);

    NetworkProfile {
        outgoingDelayMs = Math.max(0, Math.min(MAX_DELAY_MS, outgoingDelayMs));
        incomingDelayMs = Math.max(0, Math.min(MAX_DELAY_MS, incomingDelayMs));
        outgoingLossPercent = percent(outgoingLossPercent);
        incomingLossPercent = percent(incomingLossPercent);
    }

    private static double percent(double value) {
        return Double.isFinite(value) ? Math.max(0d, Math.min(100d, value)) : 0d;
    }

    long outgoingNanos(boolean oneSecondKey) {
        return TimeUnit.MILLISECONDS.toNanos(Math.max(outgoingDelayMs, oneSecondKey ? 1000 : 0));
    }

    long incomingNanos() { return TimeUnit.MILLISECONDS.toNanos(incomingDelayMs); }
    boolean hasEffects() { return outgoingDelayMs != 0 || incomingDelayMs != 0 || outgoingLossPercent != 0 || incomingLossPercent != 0; }
    NetworkProfile withoutEffects() { return new NetworkProfile(0, 0, 0, 0, buffers); }

    static boolean lose(double percent, DoubleSupplier uniformPercent) {
        return percent >= 100 || (percent > 0 && uniformPercent.getAsDouble() < percent);
    }
}

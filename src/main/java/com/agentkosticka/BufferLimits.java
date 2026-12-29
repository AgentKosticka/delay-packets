package com.agentkosticka;

record BufferLimits(int outgoingMessages, int incomingMessages, int outgoingMiB, int incomingMiB) {
    static final int DEFAULT_MESSAGES = 16_384;
    static final int DEFAULT_MIB = 128;
    static final int HARD_MESSAGES = 131_072;
    static final int MAX_MIB = 512;
    static final long MIB = 1024L * 1024;
    static final long HARD_BYTES = Math.min(MAX_MIB * MIB,
            Math.max(16 * MIB, Runtime.getRuntime().maxMemory() / 4));
    static final BufferLimits DEFAULT = new BufferLimits(DEFAULT_MESSAGES, DEFAULT_MESSAGES, DEFAULT_MIB, DEFAULT_MIB);

    BufferLimits {
        outgoingMessages = bound(outgoingMessages, HARD_MESSAGES);
        incomingMessages = bound(incomingMessages, HARD_MESSAGES);
        outgoingMiB = bound(outgoingMiB, MAX_MIB);
        incomingMiB = bound(incomingMiB, MAX_MIB);
    }

    private static int bound(int value, int maximum) { return Math.max(0, Math.min(value, maximum)); }

    String exceeded(boolean incoming, int count, long bytes) {
        String direction = incoming ? "Incoming" : "Outgoing";
        int messages = incoming ? incomingMessages : outgoingMessages;
        int mib = incoming ? incomingMiB : outgoingMiB;
        if (count > HARD_MESSAGES) return direction + " emergency message limit (" + HARD_MESSAGES + ")";
        if (bytes > HARD_BYTES) return direction + " emergency memory limit (" + HARD_BYTES / MIB + " MiB)";
        if (messages != 0 && count > messages) return direction + " message limit (" + messages + ")";
        if (mib != 0 && bytes > mib * MIB) return direction + " memory budget (" + mib + " MiB)";
        // Check periodically to catch other live-world heap use, not merely this queue's estimate.
        if (count >= 256 && (count & 255) == 0) {
            var runtime = Runtime.getRuntime();
            long available = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
            if (available < Math.min(64 * MIB, runtime.maxMemory() / 16))
                return direction + " emergency heap headroom";
        }
        return null;
    }
}

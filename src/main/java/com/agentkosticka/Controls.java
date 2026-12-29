package com.agentkosticka;

/** Immutable snapshot transferred from the client thread to one connection's event loop. */
record Controls(boolean holdOut, boolean holdIn, boolean blocks, boolean entities, boolean timed,
                NetworkProfile network) {
    Controls(boolean holdOut, boolean holdIn, boolean blocks, boolean entities, boolean timed) {
        this(holdOut, holdIn, blocks, entities, timed, NetworkProfile.NONE);
    }

    static final Controls OFF = new Controls(false, false, false, false, false);

    boolean delaying() {
        return holdOut || timed || network.outgoingDelayMs() > 0;
    }

    boolean trackingPlayerGhost() { return delaying() || network.outgoingLossPercent() > 0; }
    boolean previewIncoming() { return holdIn || network.incomingDelayMs() > 0 || network.incomingLossPercent() > 0; }
    boolean active() { return holdIn || holdOut || blocks || entities || timed || network.hasEffects(); }

    static boolean active(boolean toggle, boolean previous, boolean down, int clicks) {
        return toggle ? previous ^ ((clicks & 1) != 0) : down;
    }
}

package com.agentkosticka;

import net.minecraft.client.player.RemotePlayer;

/** Detached visual data from the client tick that produced an outgoing packet. */
public interface GhostFrame {
    long estimatedBytes();
    boolean valid();
    void apply(RemotePlayer model);
}

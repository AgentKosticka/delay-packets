package com.agentkosticka;

import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;

/** One bounded replay result, with its originating packet as animation identity. */
public record SpawnPreview(ClientboundAddEntityPacket packet, PendingSpawn spawn, PendingMotion.Target target) {}

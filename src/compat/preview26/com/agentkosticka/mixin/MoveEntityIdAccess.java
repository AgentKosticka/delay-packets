package com.agentkosticka.mixin;

import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read the received wire ID, including before vanilla applies a queued spawn. */
@Mixin(ClientboundMoveEntityPacket.class)
public interface MoveEntityIdAccess {
    @Accessor("entityId") int delayPackets$id();
}

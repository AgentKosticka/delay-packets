package com.agentkosticka.mixin;

import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read the received wire ID, including before vanilla applies a queued spawn. */
@Mixin(ClientboundRotateHeadPacket.class)
public interface RotateHeadIdAccess {
    @Accessor("entityId") int delayPackets$id();
}

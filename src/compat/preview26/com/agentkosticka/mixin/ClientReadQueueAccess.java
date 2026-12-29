package com.agentkosticka.mixin;

import java.util.Queue;
import net.minecraft.network.PacketProcessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only emptiness check; the mod never drains, reorders or injects game-thread work. */
@Mixin(PacketProcessor.class)
public interface ClientReadQueueAccess {
    @Accessor("packetsToBeHandled") Queue<?> delayPackets$queuedReads();
}

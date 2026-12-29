package com.agentkosticka.mixin;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AvatarRenderState.class)
public interface GhostAvatarStateAccess {
    @Mutable @Accessor("heldOnHead") void delayPackets$heldOnHead(ItemStackRenderState state);
}

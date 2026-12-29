package com.agentkosticka.mixin;

import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ArmedEntityRenderState.class)
public interface GhostArmedStateAccess {
    @Mutable @Accessor("rightHandItemState") void delayPackets$rightHand(ItemStackRenderState state);
    @Mutable @Accessor("leftHandItemState") void delayPackets$leftHand(ItemStackRenderState state);
}

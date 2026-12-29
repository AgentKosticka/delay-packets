package com.agentkosticka.mixin;

import com.agentkosticka.ClientTest;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.SnowGolemHeadLayer;
import net.minecraft.client.renderer.entity.state.SnowGolemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SnowGolemHeadLayer.class)
abstract class SnowRenderProbe {
    @Inject(method="submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/SnowGolemRenderState;FF)V", at=@At("HEAD"))
    private void observed(PoseStack pose, SubmitNodeCollector collector, int light, SnowGolemRenderState state, float yaw, float pitch, CallbackInfo ci) {
        if (!state.headBlock.isEmpty()) ClientTest.layer(state, false);
    }
}

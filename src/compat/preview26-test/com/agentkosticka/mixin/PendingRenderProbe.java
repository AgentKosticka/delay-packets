package com.agentkosticka.mixin;

import com.agentkosticka.ClientTest;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class PendingRenderProbe {
    @Inject(method="submit", at=@At("HEAD"))
    private void observed(EntityRenderState state, CameraRenderState camera, double x, double y, double z, PoseStack poses, SubmitNodeCollector collector, CallbackInfo ci) {
        ClientTest.submittedGhost(state);
        com.agentkosticka.PendingGhostProbe.submitted(state);
    }
}

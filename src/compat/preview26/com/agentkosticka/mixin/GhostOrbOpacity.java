package com.agentkosticka.mixin;

import com.agentkosticka.GhostRenderState;
import com.agentkosticka.OrbAlphaVertex;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ExperienceOrbRenderer;
import net.minecraft.client.renderer.entity.state.ExperienceOrbRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ExperienceOrbRenderer.class)
abstract class GhostOrbOpacity {
    @WrapOperation(method="submit(Lnet/minecraft/client/renderer/entity/state/ExperienceOrbRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
      at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/SubmitNodeCollector;submitCustomGeometry(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer;)V"))
    private void ghostOrb(SubmitNodeCollector collector, PoseStack poses, RenderType type,
                          SubmitNodeCollector.CustomGeometryRenderer geometry, Operation<Void> original,
                          ExperienceOrbRenderState state) {
        if (GhostRenderState.isGhost(state)) {
            var delegate = geometry; int alpha = GhostRenderState.alpha(state);
            geometry = (pose, vertices) -> delegate.render(pose,new OrbAlphaVertex(vertices,alpha));
        }
        original.call(collector,poses,type,geometry);
    }
}

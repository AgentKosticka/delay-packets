package com.agentkosticka.mixin;

import com.agentkosticka.Ghost;
import com.agentkosticka.GhostAppearance;
import com.agentkosticka.GhostLayerCollector;
import com.agentkosticka.GhostRenderState;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
// @since 26.3
import net.minecraft.client.renderer.texture.UvMapping;
// @else
//|import net.minecraft.client.renderer.texture.TextureAtlasSprite;
// @end
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class GhostOpacity {
    @Shadow public abstract Identifier getTextureLocation(LivingEntityRenderState state);

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void mark(LivingEntity entity, LivingEntityRenderState state, float partial, CallbackInfo ci) {
        if (Ghost.isGhost(entity)) GhostRenderState.mark(state, GhostAppearance.playerAlpha());
    }

    @WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
// @since 26.3
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V"))
// @else
//|            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V"))
// @end
    private void translucent(SubmitNodeCollector collector, Model<?> model, Object state, PoseStack poses,
// @since 26.3
                             RenderType type, int light, int overlay, int color, UvMapping uv, int outline,
// @else
//|                             RenderType type, int light, int overlay, int color, TextureAtlasSprite uv, int outline, net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling,
// @end
                             Operation<Void> original) {
        if (state instanceof LivingEntityRenderState living && GhostRenderState.isGhost(living)) {
            type = RenderTypes.entityTranslucent(getTextureLocation(living));
            color = GhostAppearance.tint(color, GhostRenderState.alpha(living));
        }
// @since 26.3
        original.call(collector, model, state, poses, type, light, overlay, color, uv, outline);
// @else
//|        original.call(collector, model, state, poses, type, light, overlay, color, uv, outline, crumbling);
// @end
    }

    @WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V"))
    private void layers(RenderLayer<?, ?> layer, PoseStack poses, SubmitNodeCollector collector, int light,
                        EntityRenderState state, float yaw, float pitch, Operation<Void> original) {
        if (GhostRenderState.isGhost(state)) collector = new GhostLayerCollector(collector, GhostRenderState.alpha(state));
        original.call(layer, poses, collector, light, state, yaw, pitch);
    }
}

package com.agentkosticka.mixin;

import com.agentkosticka.ClientTest;
import com.agentkosticka.GhostLayerCollector;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=GhostLayerCollector.class, remap=false)
abstract class GenericLayerRenderProbe {
    @WrapOperation(method="submitBlockModel", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitBlockModel(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;Ljava/util/List;[IIII)V", remap=false))
    private void block(OrderedSubmitNodeCollector collector, PoseStack poses, RenderType type,
                       java.util.List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts,
                       int[] tints, int light, int overlay, int outline, Operation<Void> original) {
        ClientTest.submittedLayerBlock(type,tints);
        original.call(collector,poses,type,parts,tints,light,overlay,outline);
    }

    @WrapOperation(method="submitModel", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V", remap=false))
    private void observed(OrderedSubmitNodeCollector collector, Model<?> model, Object state, PoseStack poses,
                          RenderType type, int light, int overlay, int color, UvMapping uv, int outline, Operation<Void> original) {
        ClientTest.submittedLayerModel(state,color,type);
        original.call(collector,model,state,poses,type,light,overlay,color,uv,outline);
    }
}

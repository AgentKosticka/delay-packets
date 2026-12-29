package com.agentkosticka.mixin;

import com.agentkosticka.GhostRenderState;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.layers.SnowGolemHeadLayer;
import net.minecraft.client.renderer.entity.state.SnowGolemRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.ArrayList;

@Mixin(SnowGolemHeadLayer.class)
abstract class GhostSnowGolemHead {
    @WrapOperation(method="submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/SnowGolemRenderState;FF)V",
            at=@At(value="INVOKE", target="Lnet/minecraft/client/renderer/block/BlockModelRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void pumpkin(BlockModelRenderState head, PoseStack poses, SubmitNodeCollector collector,
                         int light, int overlay, int outline, Operation<Void> original,
                         @Local(argsOnly=true) SnowGolemRenderState state) {
        if (!GhostRenderState.isGhost(state)) {
            original.call(head,poses,collector,light,overlay,outline);
            return;
        }
        // The display-context pumpkin can use a special renderer. Its ordinary block
        // model is sufficient here; the vanilla layer has already set the head pose.
        var block = Blocks.CARVED_PUMPKIN.defaultBlockState();
        var model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(block);
        var parts = new ArrayList<BlockStateModelPart>();
        model.collectParts(RandomSource.create(42), parts);
        collector.submitBlockModel(poses, RenderTypes.solidMovingBlock(), parts, new int[0], light, overlay, 0);
    }
}

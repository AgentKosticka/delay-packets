package com.agentkosticka.mixin;

import com.agentkosticka.PendingBlocks;
import com.agentkosticka.PendingGhostProbe;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value=PendingBlocks.class, remap=false)
abstract class PendingBlockRenderProbe {
    @Inject(method="submit", at=@At("TAIL"))
    private static void submitted(BlockPos pos, List<BlockStateModelPart> parts, int[] tints, Identifier atlas,
                                  int light, int alpha, Vec3 eye, PoseStack pose, SubmitNodeCollector collector, CallbackInfo ci) {
        PendingGhostProbe.submittedBlock(pos, parts, alpha);
    }
}

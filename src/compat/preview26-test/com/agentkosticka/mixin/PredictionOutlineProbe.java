package com.agentkosticka.mixin;

import com.agentkosticka.BlockPredictionRegression;
import com.agentkosticka.PendingBlockPrediction;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=PendingBlockPrediction.class,remap=false)
abstract class PredictionOutlineProbe {
    @Inject(method="outline",at=@At("HEAD"))
    private static void emitted(BlockPos pos, int color, boolean localPrediction, CallbackInfo ci) {
        BlockPredictionRegression.outline(pos,color,localPrediction);
    }
}

package com.agentkosticka.mixin;

import com.agentkosticka.OutgoingInterpolationRegression;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
abstract class OutgoingInterpolationExtractProbe {
    @Inject(method="extractEntity", at=@At("RETURN"))
    private void extracted(Entity entity, float partial, CallbackInfoReturnable<EntityRenderState> cir) {
        OutgoingInterpolationRegression.extracted(entity, partial, cir.getReturnValue());
    }
}

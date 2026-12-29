package com.agentkosticka.mixin;
import com.agentkosticka.OrbAlphaVertex;
import com.agentkosticka.SpriteRegression;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=OrbAlphaVertex.class,remap=false)
abstract class SpriteOrbOpacityProbe {
    @Shadow @Final private int alpha;
    @Inject(method="setColor(IIII)Lcom/mojang/blaze3d/vertex/VertexConsumer;",at=@At("HEAD"))
    private void submitted(int r,int g,int b,int a,CallbackInfoReturnable<VertexConsumer> ci){
        if(a==128)SpriteRegression.orbOpacity(alpha);
    }
}

package com.agentkosticka.mixin;
import com.agentkosticka.GhostLayerCollector;
import com.agentkosticka.SpriteRegression;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.item.ItemStackRenderState;
// @since 26.3
import net.minecraft.client.resources.model.geometry.ItemQuads;
// @end
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=GhostLayerCollector.class,remap=false)
abstract class SpriteItemOpacityProbe {
    @Shadow @Final private int alpha;
    @Inject(method="submitItem",at=@At("HEAD"))
// @since 26.3
    private void submitted(PoseStack pose,ItemDisplayContext context,int light,int overlay,int outline,int[] tints,ItemQuads quads,ItemStackRenderState.FoilType foil,CallbackInfo ci){
// @else
//|    private void submitted(PoseStack pose,ItemDisplayContext context,int light,int overlay,int outline,int[] tints,java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads,ItemStackRenderState.FoilType foil,CallbackInfo ci){
// @end
// @since 26.3
        if(context==ItemDisplayContext.GROUND && !quads.all().isEmpty())SpriteRegression.itemOpacity(alpha);
// @else
//|        if(context==ItemDisplayContext.GROUND && !quads.isEmpty())SpriteRegression.itemOpacity(alpha);
// @end
    }
}

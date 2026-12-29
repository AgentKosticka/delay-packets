package com.agentkosticka.mixin;

import com.agentkosticka.Ghost;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelExtractor.class)
abstract class RenderGhost {
    @ModifyExpressionValue(method = RenderTarget.METHOD, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"))
    private Iterable<Entity> delayPackets$ghost(Iterable<Entity> original) {
        return Ghost.render(original);
    }
}

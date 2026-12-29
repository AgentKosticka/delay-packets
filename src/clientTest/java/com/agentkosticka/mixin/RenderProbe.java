package com.agentkosticka.mixin;

import com.agentkosticka.ClientTest;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class RenderProbe {
    @Inject(method = "render", at = @At("RETURN"))
    private void rendered(CallbackInfo ci, @Local(argsOnly = true) Entity entity) {
        ClientTest.rendered(entity);
    }
}

package com.agentkosticka.mixin;

import com.agentkosticka.Ghost;
import com.agentkosticka.GhostAppearance;
import com.agentkosticka.GhostRenderState;
import com.agentkosticka.PlayerRenderSnapshot;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
abstract class GhostFinalState {
    @Inject(method = "extractEntity", at = @At("RETURN"), cancellable = true)
    private void ghost(Entity entity, float partial, CallbackInfoReturnable<EntityRenderState> cir) {
        if (!Ghost.isGhost(entity)) return;
        EntityRenderState state = cir.getReturnValue();
        // Historical avatar extraction must never override the interpolated spatial position.
        var position = Ghost.renderPosition(partial);
        state.x = position.x; state.y = position.y; state.z = position.z;
        if (Ghost.frame() instanceof PlayerRenderSnapshot frame && frame.valid())
            state = frame.render(state);
        GhostRenderState.mark(state, GhostAppearance.playerAlpha());
        cir.setReturnValue(state);
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void invalidate(ResourceManager manager, CallbackInfo ci) { PlayerRenderSnapshot.resourcesReloaded(); }
}

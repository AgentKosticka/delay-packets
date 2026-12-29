package com.agentkosticka.mixin;

import com.agentkosticka.Ghost;
import com.agentkosticka.GhostAppearance;
import com.agentkosticka.GhostRenderState;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.SwingAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
abstract class GhostFinalState {
    @Inject(method = "extractEntity", at = @At("RETURN"))
    private void ghost(Entity entity, float partial, CallbackInfoReturnable<EntityRenderState> cir) {
        if (!Ghost.isGhost(entity)) return;
        EntityRenderState state = cir.getReturnValue();
        GhostRenderState.mark(state, GhostAppearance.playerAlpha());
        if (state instanceof ArmedEntityRenderState armed) {
            float swing = Ghost.swingProgress();
            if (swing > 0) {
                armed.currentSwing = new LivingEntity.SwingDescription(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, 6);
                armed.swingAnimation = swing;
            }
        }
    }
}

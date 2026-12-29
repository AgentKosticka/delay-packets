package com.agentkosticka.mixin;

import com.agentkosticka.Ghost;
import com.agentkosticka.OutgoingInterpolationRegression;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=Ghost.class,remap=false)
abstract class GhostMotionProbe {
    @Shadow private static RemotePlayer model;
    @Unique private static Vec3 delayProbe$before;
    @Inject(method="update",at=@At("HEAD"),remap=false)
    private static void before(CallbackInfo ci) { delayProbe$before = model == null ? null : model.position(); }
    @Inject(method="update",at=@At("RETURN"),remap=false)
    private static void after(CallbackInfo ci) {
        OutgoingInterpolationRegression.motionTick(Minecraft.getInstance(), delayProbe$before, model == null ? null : model.position());
    }
}

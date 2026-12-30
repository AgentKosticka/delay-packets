package com.agentkosticka.mixin;

import com.agentkosticka.GhostFrames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class GhostOutboundCapture {
    @Shadow @Final protected Minecraft minecraft;
    @Shadow @Final protected Connection connection;

    @Inject(method = "send", at = @At("HEAD"))
    private void capture(Packet<?> packet, CallbackInfo ci) {
        if (!minecraft.isSameThread() || minecraft.player == null || minecraft.getConnection() != (Object)this) return;
        if (packet instanceof ServerboundMovePlayerPacket || packet instanceof ServerboundPlayerInputPacket
// @since 26.3
                || packet instanceof ServerboundPlayerCommandPacket || packet instanceof ServerboundPunchPacket
// @else
//|                || packet instanceof ServerboundPlayerCommandPacket || packet instanceof ServerboundSwingPacket
// @end
                || packet instanceof ServerboundPlayerActionPacket || packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundUseItemOnPacket || packet instanceof ServerboundSetCarriedItemPacket)
            GhostFrames.capture(minecraft.player, packet, connection);
    }
}

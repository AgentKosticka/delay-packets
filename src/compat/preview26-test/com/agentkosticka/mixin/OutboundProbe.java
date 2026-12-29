package com.agentkosticka.mixin;

import com.agentkosticka.ClientTest;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class OutboundProbe {
    @Inject(method="send", at=@At("HEAD"))
    private void movement(Packet<?> packet, CallbackInfo ci) {
        ClientTest.checkPacket(packet);
    }
}

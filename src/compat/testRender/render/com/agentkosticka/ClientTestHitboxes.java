package com.agentkosticka;

import net.minecraft.client.Minecraft;

final class ClientTestHitboxes {
    static void enable(Minecraft client) {
        client.getEntityRenderDispatcher().setRenderHitBoxes(true);
    }
}

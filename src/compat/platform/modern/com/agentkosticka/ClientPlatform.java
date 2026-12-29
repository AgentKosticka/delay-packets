package com.agentkosticka;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

final class ClientPlatform {
    static KeyMapping register(KeyMapping key) {
        return KeyMappingHelper.registerKeyMapping(key);
    }

    static void message(LocalPlayer player, Component text) {
        player.sendSystemMessage(text);
    }
}

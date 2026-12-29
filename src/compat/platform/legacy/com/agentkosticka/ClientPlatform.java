package com.agentkosticka;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

final class ClientPlatform {
    static KeyMapping register(KeyMapping key) {
        return KeyBindingHelper.registerKeyBinding(key);
    }

    static void message(LocalPlayer player, Component text) {
        player.displayClientMessage(text, false);
    }
}

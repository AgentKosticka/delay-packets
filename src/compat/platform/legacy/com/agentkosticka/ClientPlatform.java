package com.agentkosticka;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import net.minecraft.network.protocol.Packet;

final class ClientPlatform {
    static void registerPreview() {}
    static long retainedBytes(Packet<?> packet) { return -1; }

    static KeyMapping register(KeyMapping key) {
        return KeyBindingHelper.registerKeyBinding(key);
    }

    static void message(LocalPlayer player, Component text) {
        player.displayClientMessage(text, false);
    }
}

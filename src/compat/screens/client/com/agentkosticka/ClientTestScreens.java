package com.agentkosticka;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

final class ClientTestScreens {
    static Screen current(Minecraft client) {
        return client.screen;
    }

    static boolean ready(Minecraft client) {
        return client.getOverlay() == null;
    }

    static void show(Minecraft client, Screen screen) {
        client.setScreen(screen);
    }
}

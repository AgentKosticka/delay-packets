package com.agentkosticka;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

final class ClientTestScreens {
    static Screen current(Minecraft client) {
        return client.gui.screen();
    }

    static boolean ready(Minecraft client) {
        return client.gui.overlay() == null;
    }

    static void show(Minecraft client, Screen screen) {
        client.gui.setScreen(screen);
    }
}

package com.agentkosticka;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;

final class GhostModel {
    static RemotePlayer create(ClientLevel level, GameProfile profile) {
        return new RemotePlayer(level, profile);
    }
}

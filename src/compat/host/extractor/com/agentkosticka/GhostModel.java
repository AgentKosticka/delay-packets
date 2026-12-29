package com.agentkosticka;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;

final class GhostModel {
    static RemotePlayer create(ClientLevel level, GameProfile profile) {
        RemotePlayer model = new RemotePlayer(level, profile);
        // From 26.2, client-side construction leaves the ID unset. Item rendering needs
        // a real ID, even for an unregistered player. Avoid the -1 sentinel and used IDs.
        int id = -2;
        while (level.getEntity(id) != null) id--;
        model.setId(id);
        return model;
    }
}

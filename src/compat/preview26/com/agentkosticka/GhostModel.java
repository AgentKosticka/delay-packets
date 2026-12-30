package com.agentkosticka;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;

final class GhostModel {
    static void animate(RemotePlayer model, float speed) {
        model.walkAnimation.update(speed, 0.45f, 1f);
    }

    static RemotePlayer create(ClientLevel level, GameProfile profile) {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        RemotePlayer model = new RemotePlayer(level, profile) {
            @Override public boolean isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart part) {
                return player.isModelPartShown(part);
            }
            @Override public net.minecraft.world.entity.player.PlayerSkin getSkin() {
                return player.getSkin();
            }
        };
        // From 26.2, client-side construction leaves the ID unset. Item rendering needs
        // a real ID, even for an unregistered player. Avoid the -1 sentinel and used IDs.
        int id = -2;
        while (level.getEntity(id) != null) id--;
        model.setId(id);
        return model;
    }
}

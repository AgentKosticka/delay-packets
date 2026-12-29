package com.agentkosticka;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.Entity;

record Position(double x, double y, double z, float yaw, float pitch) {
    static Position of(Entity player) {
        return new Position(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
    }

    Position moved(ServerboundMovePlayerPacket move) {
        return new Position(move.getX(x), move.getY(y), move.getZ(z), move.getYRot(yaw), move.getXRot(pitch));
    }
}

package com.agentkosticka;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

final class Movement {
    static ServerboundMovePlayerPacket pos(double x, double y, double z) {
        return new ServerboundMovePlayerPacket.Pos(x, y, z, true, false);
    }

    static ServerboundMovePlayerPacket rot(float yaw, float pitch) {
        return new ServerboundMovePlayerPacket.Rot(yaw, pitch, true, false);
    }
}

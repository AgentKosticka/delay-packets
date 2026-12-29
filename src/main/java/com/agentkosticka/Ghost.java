package com.agentkosticka;

import com.google.common.collect.Iterables;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.List;

/** A render-only snapshot, never registered with the world or ticked by the simulation. */
public final class Ghost {
    private static RemotePlayer model;
    private static ClientLevel level;
    private static LocalPlayer owner;

    private Ghost() {}

    static void update(Minecraft client, Position position) {
        LocalPlayer player = client.player;
        if (position == null || player == null || client.level == null) {
            clear();
            return;
        }
        if (owner != player || level != client.level) {
            level = client.level;
            owner = player;
            model = GhostModel.create(level, player.getGameProfile());
            model.noPhysics = true;
            model.setPose(player.getPose());
            model.setShiftKeyDown(player.isShiftKeyDown());
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                model.setItemSlot(slot, player.getItemBySlot(slot).copy());
            }
        }
        model.setPos(position.x(), position.y(), position.z());
        model.setYRot(position.yaw());
        model.setXRot(position.pitch());
        model.yBodyRot = model.yBodyRotO = model.yHeadRot = model.yHeadRotO = position.yaw();
        model.setOldPosAndRot();
    }

    static void clear() {
        model = null;
        owner = null;
        level = null;
    }

    public static Iterable<Entity> render(Iterable<Entity> original) {
        if (model == null) return original;
        Minecraft client = Minecraft.getInstance();
        if (client.level != level || client.player != owner) return original;
        return Iterables.concat(original, List.of(model));
    }
}

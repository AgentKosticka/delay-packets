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
    private static long swingAt = Long.MIN_VALUE;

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
            model.setPos(position.x(), position.y(), position.z());
            model.setYRot(position.yaw()); model.setXRot(position.pitch());
            model.setOldPosAndRot();
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                model.setItemSlot(slot, player.getItemBySlot(slot).copy());
            }
        }
        model.setOldPosAndRot();
        model.yBodyRotO = model.yBodyRot;
        model.yHeadRotO = model.yHeadRot;
        var before = model.position();
        var next = before.lerp(new net.minecraft.world.phys.Vec3(position.x(), position.y(), position.z()), 0.5);
        if (next.distanceToSqr(new net.minecraft.world.phys.Vec3(position.x(), position.y(), position.z())) < 0.0001)
            next = new net.minecraft.world.phys.Vec3(position.x(), position.y(), position.z());
        model.setPos(next);
        model.setYRot(net.minecraft.util.Mth.rotLerp(0.5f, model.getYRot(), position.yaw()));
        model.setXRot(net.minecraft.util.Mth.lerp(0.5f, model.getXRot(), position.pitch()));
        model.yBodyRot = model.yHeadRot = model.getYRot();
        GhostModel.animate(model, (float) Math.min(1, before.distanceTo(next) * 4));
        model.tickCount++;
        model.setPose(player.getPose());
        model.setShiftKeyDown(player.isShiftKeyDown());

    }

    static void clear() {
        model = null;
        owner = null;
        level = null;
        swingAt = Long.MIN_VALUE;
    }

    static void swingAt(long nanos) { swingAt = nanos; }

    public static float swingProgress() {
        if (swingAt == Long.MIN_VALUE) return 0;
        long age = System.nanoTime() - swingAt;
        return age >= 0 && age < 300_000_000L ? Math.max(0.001f, age / 300_000_000f) : 0;
    }

    public static boolean isGhost(Entity entity) { return entity == model; }

    public static Iterable<Entity> render(Iterable<Entity> original) {
        if (model == null || GhostAppearance.playerAlpha() == 0) return original;
        Minecraft client = Minecraft.getInstance();
        if (client.level != level || client.player != owner || model.position().distanceToSqr(owner.position()) < 0.01) return original;
        return Iterables.concat(original, List.of(model));
    }
}

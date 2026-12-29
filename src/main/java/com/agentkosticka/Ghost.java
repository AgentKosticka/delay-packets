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
    private static GhostFrame frame;

    private Ghost() {}

    static void update(Minecraft client, DelayHandler.Sent sample) {
        LocalPlayer player = client.player;
        if (sample == null || player == null || client.level == null) {
            clear();
            return;
        }
        Position position = sample.position();
        GhostFrame historical = sample.frame();
        if (owner != player || level != client.level) {
            level = client.level;
            owner = player;
            model = GhostModel.create(level, player.getGameProfile());
            model.noPhysics = true;
            frame = null;
            if (historical == null) {
                model.setPose(player.getPose());
                model.setShiftKeyDown(player.isShiftKeyDown());
            }
            model.setPos(position.x(), position.y(), position.z());
            model.setYRot(position.yaw()); model.setXRot(position.pitch());
            model.setOldPosAndRot();
            if (historical == null) for (EquipmentSlot slot : EquipmentSlot.values()) {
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
        if (historical == null) {
            model.yBodyRot = model.yHeadRot = model.getYRot();
            GhostModel.animate(model, (float) Math.min(1, before.distanceTo(next) * 4));
            model.tickCount++;
        } else if (frame != historical && historical.valid()) {
            historical.apply(model);
        }
        frame = historical;

    }

    static void clear() {
        model = null;
        owner = null;
        frame = null;
        level = null;
    }

    public static GhostFrame frame() { return frame; }
    public static boolean isGhost(Entity entity) { return entity == model; }

    public static Iterable<Entity> render(Iterable<Entity> original) {
        Minecraft client = Minecraft.getInstance();
        if (model == null || (frame != null && !frame.valid()) || !GhostAppearance.playerEnabled(client)) return original;
        if (client.level != level || client.player != owner || model.position().distanceToSqr(owner.position()) < 0.01) return original;
        return Iterables.concat(original, List.of(model));
    }
}

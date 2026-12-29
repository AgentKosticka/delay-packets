package com.agentkosticka;

import com.google.common.collect.Iterables;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** A render-only snapshot, never registered with the world or ticked by the simulation. */
public final class Ghost {
    private static RemotePlayer model;
    private static ClientLevel level;
    private static LocalPlayer owner;
    private static GhostFrame frame;
    // These are visual tick endpoints, independent of the frozen historical avatar frame.
    private static Vec3 renderFrom, renderTo, lastDestination;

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
            renderFrom = renderTo = lastDestination = model.position();
            model.setYRot(position.yaw()); model.setXRot(position.pitch());
            model.setOldPosAndRot();
            if (historical == null) for (EquipmentSlot slot : EquipmentSlot.values()) {
                model.setItemSlot(slot, player.getItemBySlot(slot).copy());
            }
        }
        model.setOldPosAndRot();
        model.yBodyRotO = model.yBodyRot;
        model.yHeadRotO = model.yHeadRot;
        Vec3 before = renderTo;
        Vec3 destination = new Vec3(position.x(), position.y(), position.z());
        // A world-scale jump between released positions is a relocation, not a
        // walking path. Avoid drawing a fictitious trip across chunks. Smaller
        // changes always interpolate, regardless of the delay configuration.
        boolean relocated = lastDestination.distanceToSqr(destination) > 64 * 64;
        Vec3 next = relocated ? destination : before.lerp(destination, 0.5);
        if (next.distanceToSqr(destination) < 0.0001) next = destination;
        renderFrom = relocated ? destination : before;
        renderTo = next;
        lastDestination = destination;
        model.setPos(next);
        if (relocated) model.setOldPosAndRot();
        // Vanilla resets xOld/yOld/zOld on every extraction of an entity whose
        // tickCount is zero. This model is never world-ticked, so advance only
        // its render clock. A captured pose still supplies its own frozen age.
        model.tickCount = Math.max(1, model.tickCount + 1);
        model.setYRot(net.minecraft.util.Mth.rotLerp(0.5f, model.getYRot(), position.yaw()));
        model.setXRot(net.minecraft.util.Mth.lerp(0.5f, model.getXRot(), position.pitch()));
        if (historical == null) {
            model.yBodyRot = model.yHeadRot = model.getYRot();
            GhostModel.animate(model, (float) Math.min(1, before.distanceTo(next) * 4));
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
        renderFrom = renderTo = lastDestination = null;
    }

    public static GhostFrame frame() { return frame; }
    public static Vec3 renderPosition(float partial) {
        return renderFrom.lerp(renderTo, Math.max(0f, Math.min(1f, partial)));
    }
    public static boolean isGhost(Entity entity) { return entity == model; }

    public static Iterable<Entity> render(Iterable<Entity> original) {
        Minecraft client = Minecraft.getInstance();
        if (model == null || (frame != null && !frame.valid()) || !GhostAppearance.playerEnabled(client)) return original;
        if (client.level != level || client.player != owner || model.position().distanceToSqr(owner.position()) < 0.01) return original;
        return Iterables.concat(original, List.of(model));
    }
}

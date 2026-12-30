package com.agentkosticka;

import net.minecraft.util.Mth;
// @since 26.3
import net.minecraft.world.entity.PositionPath;
// @end
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Interpolates received positions without moving or ticking a world entity. */
public final class PendingMotion {
    public record Aim(Vec3 position, float yaw, float pitch, float headYaw) {
        Aim interpolate(Aim end, float fraction) {
            return new Aim(position.lerp(end.position, fraction), Mth.rotLerp(fraction, yaw, end.yaw),
                    Mth.lerp(fraction, pitch, end.pitch), Mth.rotLerp(fraction, headYaw, end.headYaw));
        }
    }

    /** The packet token distinguishes new observations from the same queued packet next frame. */
// @since 26.3
    public record Target(Aim aim, PositionPath path, Packet<?> movement, Packet<?> teleport, Aim snap,
// @else
//|    public record Target(Aim aim, Vec3 path, Packet<?> movement, Packet<?> teleport, Aim snap,
// @end
                         ClientboundSwingAnimationPacket swing, Packet<?> hurt, Packet<?> death) {
        public Target(Aim initial) { this(initial, null, null, null, null, null, null, null); }
// @since 26.3
        public Target move(Aim next, PositionPath route, Packet<?> packet, boolean instant) {
// @else
//|        public Target move(Aim next, Vec3 route, Packet<?> packet, boolean instant) {
// @end
            return new Target(next, route, packet, instant ? packet : teleport, instant ? next : snap, swing, hurt, death);
        }
        public Target rotate(Aim next) { return new Target(next, path, movement, teleport, snap, swing, hurt, death); }
        public Target swing(ClientboundSwingAnimationPacket packet) {
            return new Target(aim, path, movement, teleport, snap, packet, hurt, death);
        }
        public Target hurt(Packet<?> packet) { return new Target(aim, path, movement, teleport, snap, swing, packet, death); }
        // Health and the death event can both arrive for one death. Preserve its first token.
        public Target die(Packet<?> packet) { return death == null ? new Target(aim, path, movement, teleport, snap, swing, hurt, packet) : this; }
        public Target revive() { return death == null ? this : new Target(aim, path, movement, teleport, snap, swing, hurt, null); }
    }

    private record Step(Vec3 end, float ticks) {}
    private final float updateTicks;
    private Aim current, from, to;
    private Aim rotationFrom, rotationTo;
    private List<Step> path = List.of();
    private float elapsed, duration, rotationElapsed, phase, speed, age;
    private Packet<?> movement, teleport, hurt, death;
    private ClientboundSwingAnimationPacket swing;
    private float swingAge = Float.POSITIVE_INFINITY, hurtAge = Float.POSITIVE_INFINITY;
    private float deathTime;

    public PendingMotion(Aim initial, int interval, float phase, float speed, float age) {
        this.current = this.from = this.to = this.rotationFrom = this.rotationTo = initial;
        this.updateTicks = Math.max(1, Math.min(20, interval));
        this.phase = phase; this.speed = speed; this.age = age;
    }

    public void observe(Target target) {
        if (target.teleport() != null && target.teleport() != teleport) {
            current = from = to = rotationFrom = rotationTo = target.snap();
            elapsed = duration = rotationElapsed = speed = 0;
            path = List.of();
        }
        teleport = target.teleport();
        boolean moved = target.movement() != null && movement != target.movement();
        if (moved || !target.aim().position().equals(to.position())) {
            from = current;
            to = target.aim();
            elapsed = 0;
            path = route(moved ? target.path() : null, to.position());
            duration = path.stream().map(Step::ticks).reduce(0f, Float::sum);
        }
        var aim = target.aim();
        if (aim.yaw() != rotationTo.yaw() || aim.pitch() != rotationTo.pitch() || aim.headYaw() != rotationTo.headYaw()) {
            rotationFrom = current;
            rotationTo = aim;
            rotationElapsed = 0;
        }
        movement = target.movement();
        if (target.swing() != null && target.swing() != swing) swingAge = 0;
        swing = target.swing();
        if (target.hurt() != null && target.hurt() != hurt) hurtAge = 0;
        hurt = target.hurt();
        // Queue snapshots may lose their first death packet during partial replay.
        // As long as they still describe a death, do not restart the visual clock.
        if (target.death() == null) deathTime = 0;
        else if (death == null) deathTime = 1; // vanilla's rotation starts from deathTime = 1
        death = target.death();
    }

// @since 26.3
    private List<Step> route(PositionPath route, Vec3 end) {
// @else
//|    private List<Step> route(Vec3 route, Vec3 end) {
// @end
// @since 26.3
        if (route instanceof PositionPath.Stepped stepped && !stepped.steps().isEmpty()) {
            var steps = new ArrayList<Step>();
            // A PositionStep tickOffset is its duration, not its absolute time.
            for (var step : stepped.steps()) {
                if (steps.size() >= 32) return List.of(new Step(end, updateTicks));
                steps.add(new Step(step.position(), Math.max(1, Math.min(20, step.tickOffset()))));
            }
            if (steps.getLast().end().equals(end)) return List.copyOf(steps);
        }
// @end
        return List.of(new Step(end, updateTicks));
    }

    public void advance(float ticks) {
        ticks = Math.max(0, Math.min(20, ticks));
        if (ticks == 0) return;
        Vec3 before = current.position();
        Vec3 position = before;
        if (duration > 0) {
            // The first render delta includes time before this packet was observed.
            // Show one intermediate frame even after a slow chunk or shader load.
            float movementTicks = elapsed == 0 ? Math.min(ticks, 1f) : ticks;
            elapsed = Math.min(duration, elapsed + movementTicks);
            position = elapsed == duration ? to.position() : samplePath(elapsed);
        }
        // Head-only look packets must not restart a movement path.
        rotationElapsed = Math.min(updateTicks, rotationElapsed + ticks);
        Aim angles = rotationFrom.interpolate(rotationTo, rotationElapsed / updateTicks);
        current = new Aim(position, angles.yaw(), angles.pitch(), angles.headYaw());
        // The visual walk cycle is based on this ghost's movement, not the delayed entity.
        double distance = current.position().subtract(before).horizontalDistance();
        float desired = (float) Math.min(1, 4 * distance / ticks);
        speed += (desired - speed) * (1f - (float)Math.pow(0.6, ticks));
        phase += speed * ticks;
        age += ticks;
        swingAge += ticks; hurtAge += ticks;
        if (death != null) deathTime = Math.min(LivingEntity.DEATH_DURATION, deathTime + ticks);
    }

    private Vec3 samplePath(float time) {
        Vec3 start = from.position();
        for (Step step : path) {
            if (time <= step.ticks()) return start.lerp(step.end(), time / step.ticks());
            time -= step.ticks();
            start = step.end();
        }
        return to.position();
    }

    public Aim aim() { return current; }
    public float phase() { return phase; }
    public float speed() { return speed; }
    public float age() { return age; }
    public float deathTime() { return deathTime; }
    public boolean hurt() { return hurt != null && hurtAge < 10; }
// @since 26.3
    public LivingEntity.SwingDescription swing() {
        if (swing == null || swingAge >= Math.max(1, swing.animation().duration())) return null;
        return new LivingEntity.SwingDescription(swing.hand(), swing.animation(), Math.max(1, swing.animation().duration()));
    }
    public float swingProgress() {
        return swing() == null ? 0f : Math.min(1, swingAge / Math.max(1, swing.animation().duration()));
    }
// @else
//|    // Legacy animation packets carry only the hand. Vanilla's default swing lasts six ticks.
//|    public net.minecraft.world.InteractionHand swing() {
//|        if (swing == null || swingAge >= 6) return null;
//|        return swing.getAction() == ClientboundAnimatePacket.SWING_OFF_HAND
//|                ? net.minecraft.world.InteractionHand.OFF_HAND : net.minecraft.world.InteractionHand.MAIN_HAND;
//|    }
//|    public float swingProgress() { return swing() == null ? 0f : swingAge / 6f; }
// @end
}

package com.agentkosticka;

import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityTypes;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class PendingGhostProbe {
    private record BlockSample(Set<String> textures, int alpha) {}
    private record PigSample(double x, float phase, float speed) {}
    private static final HashMap<BlockPos, BlockSample> blocks = new HashMap<>();
    private static final ArrayDeque<PigSample> pigs = new ArrayDeque<>();

    public static synchronized void reset() { blocks.clear(); pigs.clear(); }

    public static void verifyMotion() {
        var zero = new net.minecraft.world.phys.Vec3(0,0,0);
        var end = new net.minecraft.world.phys.Vec3(3,0,0);
        var motion = new PendingMotion(new PendingMotion.Aim(zero,170,0,170), 3, 10, 0, 40);
        var packet = new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(0,0,1);
        var target = new PendingMotion.Target(motion.aim()).move(new PendingMotion.Aim(end,-170,15,-170),
// @since 26.3
                net.minecraft.world.entity.PositionPath.of(end), packet, false);
// @else
//|                end, packet, false);
// @end
        var slow = new PendingMotion(motion.aim(), 3, 10, 0, 40);
        slow.observe(target);
        slow.advance(5);
        require(Math.abs(slow.aim().position().x - 1) < 0.0001, "late first frame skipped interpolation");
        slow.advance(3);
        require(slow.aim().position().equals(end), "slow frame did not converge");
        motion.observe(target);
        motion.advance(1);
        require(Math.abs(motion.aim().position().x - 1) < 0.0001 && motion.speed() > 0 && motion.phase()>10,
                "ghost did not interpolate or advance its walk cycle");
        require(motion.aim().yaw() > 170 && motion.aim().yaw() < 180, "yaw took long route");
        motion.observe(target.rotate(new PendingMotion.Aim(end,-170,15,175)));
        motion.advance(1);
        require(Math.abs(motion.aim().position().x - 2) < 0.0001, "same movement or new head rotation restarted interpolation");
        motion.advance(1);
        require(motion.aim().position().equals(end), "ghost failed to converge");
        motion.advance(15);
        require(motion.speed() < 0.05 && motion.age() > 50, "walk cycle did not settle or age did not advance");
        var snap = new net.minecraft.world.phys.Vec3(10,0,0);
        var aim = new PendingMotion.Aim(snap,0,0,0);
        var teleport = net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket.teleport(1,
                new net.minecraft.world.entity.PositionMoveRotation(snap,zero,0,0), java.util.Set.of(), true);
// @since 26.3
        motion.observe(target.move(aim, net.minecraft.world.entity.PositionPath.of(snap), teleport, true));
// @else
//|        motion.observe(target.move(aim, snap, teleport, true));
// @end
        require(motion.aim().position().equals(snap), "teleport was interpolated");
// @since 26.3
        var turn = new net.minecraft.world.phys.Vec3(10,0,2);
        var finish = new net.minecraft.world.phys.Vec3(12,0,2);
        var route = net.minecraft.world.entity.PositionPath.stepped(List.of(
// @since 26.4
                new net.minecraft.world.entity.PositionStep(turn,1), new net.minecraft.world.entity.PositionStep(finish,2)), false);
// @else
//|                new net.minecraft.world.entity.PositionStep(turn,1), new net.minecraft.world.entity.PositionStep(finish,2)));
// @end
        target = new PendingMotion.Target(aim).move(new PendingMotion.Aim(finish,30,0,30), route,
                new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(0,0,2), false);
        motion.observe(target); motion.advance(1);
        require(motion.aim().position().equals(turn), "first received path step skipped");
        motion.observe(target); motion.advance(1);
        require(Math.abs(motion.aim().position().x-11)<0.0001 && Math.abs(motion.aim().position().z-2)<0.0001, "stepped path not interpolated");
        motion.advance(1);
        require(motion.aim().position().equals(finish), "stepped path endpoint missed");
        var swing = new net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket(1,
                net.minecraft.world.InteractionHand.OFF_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT);
        motion.observe(target.swing(swing)); motion.advance(1);
        require(motion.swing()!=null && motion.swing().hand()==net.minecraft.world.InteractionHand.OFF_HAND && motion.swingProgress()>0,
                "received swing not animated");
        motion.advance(20); motion.observe(target.swing(swing));
        require(motion.swing()==null, "same queued swing replayed every frame");
// @end
        var zeroHealth = new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(0,0,3);
        var deathEvent = new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(0,0,4);
        var dying = target.die(zeroHealth);
        motion.observe(dying); motion.advance(4);
        require(motion.deathTime()==5, "death animation did not advance");
        motion.observe(dying.die(deathEvent)); motion.advance(2);
        require(motion.deathTime()==7, "duplicate death event restarted animation");
        motion.observe(target.die(deathEvent)); motion.advance(2);
        require(motion.deathTime()==9, "released death prefix restarted animation");
        motion.advance(20);
        require(motion.deathTime()==net.minecraft.world.entity.LivingEntity.DEATH_DURATION, "death animation did not settle");
        motion.observe(target);
        require(motion.deathTime()==0, "delivered/revived death token survived");
        System.out.println("DEATH TIMELINE PASS: initial, progress, duplicate event, partial release, final pose, clear");
        System.out.println("SERVER GHOST MOTION PASS: interpolation, stepped path, walk, yaw, teleport, swing");
    }

    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    public static synchronized void submitted(EntityRenderState state) {
        DeathSequenceRegression.submitted(state);
        if (!GhostRenderState.isGhost(state) || state.entityType != EntityTypes.PIG
                || !(state instanceof LivingEntityRenderState living)) return;
        pigs.addLast(new PigSample(state.x, living.walkAnimationPos, living.walkAnimationSpeed));
        if (pigs.size() > 1024) pigs.removeFirst();
    }

    public static synchronized void submittedBlock(BlockPos pos, List<BlockStateModelPart> parts, int alpha) {
        var textures = new HashSet<String>();
        for (var part : parts) {
            for (var quad : part.getQuads(null)) textures.add(quad.materialInfo().sprite().contents().name().getPath());
            for (var side : Direction.values())
                for (var quad : part.getQuads(side)) textures.add(quad.materialInfo().sprite().contents().name().getPath());
        }
        blocks.put(pos.immutable(), new BlockSample(Set.copyOf(textures), alpha));
    }

    public static synchronized boolean blockSubmitted(BlockPos pos) { return blocks.containsKey(pos); }

    public static synchronized boolean blockAt(BlockPos pos, String texture, int alpha) {
        var block = blocks.get(pos);
        return block != null && block.alpha() == alpha && block.textures().contains(texture);
    }

    public static synchronized boolean pigMovedBetween(double start, double end) {
        double min = Math.min(start, end)+0.01, max = Math.max(start, end)-0.01;
        return pigs.stream().anyMatch(sample -> sample.x() > min && sample.x() < max && sample.speed() > 0.02f)
                && pigs.stream().map(PigSample::phase).distinct().limit(2).count() > 1;
    }
}

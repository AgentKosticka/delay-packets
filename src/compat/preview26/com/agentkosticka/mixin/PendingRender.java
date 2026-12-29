package com.agentkosticka.mixin;

import com.agentkosticka.GhostRenderState;
import com.agentkosticka.GhostAppearance;
import com.agentkosticka.PendingView;
import com.agentkosticka.PendingBlocks;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.LinkedHashMap;
import java.util.Map;

@Mixin(LevelExtractor.class)
abstract class PendingRender {
    private record Target(Vec3 position, float yaw, float pitch) {}
    private record Motion(Vec3 position, float phase) {}
    @Unique private final Map<Entity, Motion> delayPackets$motions = new java.util.IdentityHashMap<>();
    @Unique private long delayPackets$frameTime;
    @Unique private java.util.List<Packet<?>> delayPackets$lastSnapshot = java.util.List.of();
    @Unique private final Map<Entity, Target> delayPackets$entities = new LinkedHashMap<>();
    @Unique private final Map<BlockPos, BlockState> delayPackets$blocks = new LinkedHashMap<>();

    @Inject(method = "extractVisibleEntities", at = @At("TAIL"))
    private void pending(Camera camera, Frustum frustum, DeltaTracker time, LevelRenderState state, CallbackInfo ci) {
        PendingBlocks.reset(state);
        Minecraft client = Minecraft.getInstance();
        var queued = PendingView.packets(client);
        if (!PendingView.allowed(client) || queued.isEmpty()) {
            delayPackets$motions.clear(); delayPackets$entities.clear(); delayPackets$blocks.clear();
            delayPackets$lastSnapshot = java.util.List.of(); delayPackets$frameTime = 0; return;
        }
        long now = System.nanoTime();
        double dt = delayPackets$frameTime == 0 ? 0.05 : Math.min(0.1, (now - delayPackets$frameTime) / 1e9);
        delayPackets$frameTime = now;
        double blend = 1 - Math.exp(-dt * 22);
        if (queued != delayPackets$lastSnapshot) {
            delayPackets$lastSnapshot = queued;
            delayPackets$entities.clear(); delayPackets$blocks.clear();
            var removed = new java.util.HashSet<Integer>();
            for (var packet : queued) collect(client, packet, delayPackets$entities, delayPackets$blocks, removed);
            delayPackets$motions.keySet().retainAll(delayPackets$entities.keySet());
        }
        var entities = delayPackets$entities;
        var blocks = delayPackets$blocks;
        int alpha = GhostAppearance.serverAlpha();
        Vec3 eye = camera.position();
        float partial = time.getGameTimeDeltaPartialTick(true);
        var nonLiving = new java.util.ArrayList<AABB>();
        for (var entry : entities.entrySet()) {
            var entity = entry.getKey(); var target = entry.getValue();
            if (entity == client.player || entity.isInvisible()
                    || entity.isRemoved() || entity.position().distanceToSqr(target.position()) < 0.01
                    || eye.distanceToSqr(target.position()) > 64*64) continue;
            var prior = delayPackets$motions.getOrDefault(entity, new Motion(entity.position(), 0));
            Vec3 position = prior.position().lerp(target.position(), blend);
            float movement = (float)Math.min(1, prior.position().distanceTo(position) / Math.max(dt, 0.001) * 0.15);
            var motion = new Motion(position, prior.phase() + movement * (float)(dt * 20));
            delayPackets$motions.put(entity, motion);
            if (entity.position().distanceToSqr(position) < 0.01) continue;
            AABB box = entity.getBoundingBox().move(position.subtract(entity.position()));
            if (!frustum.isVisible(box) || !visible(client, eye, entity.getBoundingBox().getCenter(), null)
                    || !visible(client, eye, box.getCenter(), null)) continue;
            if (!(entity instanceof LivingEntity)) { nonLiving.add(box); continue; }
            EntityRenderState ghost = client.getEntityRenderDispatcher().getRenderer(entity).createRenderState(entity, partial);
            if (!(ghost instanceof LivingEntityRenderState living)) continue;
            ghost.x = position.x; ghost.y = position.y; ghost.z = position.z;
            living.walkAnimationSpeed = Math.max(living.walkAnimationSpeed, movement);
            living.walkAnimationPos += motion.phase();
            living.bodyRot = target.yaw(); living.yRot = 0; living.xRot = target.pitch();
            GhostRenderState.mark(ghost, alpha);
            state.entityRenderStates.add(ghost);
        }
        // Actual baked geometry for changed blocks, with depth-tested fallback markers.
        try (var collector = ((LevelExtractor)(Object)this).collectPerFrameMainThreadGizmos()) {
            for (var box : nonLiving) Gizmos.cuboid(box, GizmoStyle.strokeAndFill(GhostAppearance.tint(0x9ed6ff, alpha), 1, GhostAppearance.tint(0x9ed6ff, alpha)));
            for (var entry : blocks.entrySet()) {
                BlockPos pos = entry.getKey(); Vec3 center = Vec3.atCenterOf(pos);
                if (center.distanceToSqr(eye) > 48*48 || !client.level.hasChunkAt(pos)
                        || client.level.getBlockState(pos) == entry.getValue()
                        || !visible(client, eye, center, pos)) continue;
                if (PendingBlocks.extract(client, state, pos, entry.getValue(), alpha)) continue;
                Gizmos.cuboid(new AABB(pos).inflate(0.003), GizmoStyle.strokeAndFill(
                        GhostAppearance.tint(0x9ed6ff, alpha), 1, GhostAppearance.tint(entry.getValue().isAir() ? 0xe08787 : 0x9ed6ff, alpha)));
            }
        }
    }

    private static boolean eligible(Minecraft mc, Entity entity, Map<Entity, Target> entities) {
        return entity != mc.player && !entity.isInvisible() && !entity.isRemoved()
                && entity.position().distanceToSqr(mc.player.position()) <= 80 * 80
                && (entities.containsKey(entity) || entities.size() < 128);
    }

    private static void putBlock(Minecraft mc, Map<BlockPos, BlockState> blocks, BlockPos pos, BlockState state) {
        if (Vec3.atCenterOf(pos).distanceToSqr(mc.player.position()) > 64 * 64 || !mc.level.hasChunkAt(pos)) return;
        // Keep the most recent changes rather than losing all newer locations during a long hold.
        if (blocks.size() >= 256 && !blocks.containsKey(pos)) blocks.remove(blocks.keySet().iterator().next());
        blocks.remove(pos);
        blocks.put(pos.immutable(), state);
    }

    private static boolean visible(Minecraft mc, Vec3 eye, Vec3 target, BlockPos allowEnd) {
        var hit = mc.level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS || (allowEnd != null && allowEnd.equals(hit.getBlockPos()));
    }

    private static void collect(Minecraft mc, Packet<?> packet, Map<Entity, Target> entities, Map<BlockPos, BlockState> blocks, java.util.Set<Integer> removed) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            for (var child : bundle.subPackets()) collect(mc, child, entities, blocks, removed);
        } else if (packet instanceof ClientboundRemoveEntitiesPacket removal) {
            for (int id : removal.entityIds()) { removed.add(id); entities.remove(mc.level.getEntity(id)); }
        } else if (packet instanceof ClientboundEntityPositionSyncPacket sync && sync.hasPosition()) {
            Entity entity = mc.level.getEntity(sync.id());
            if (entity != null && !removed.contains(sync.id()) && eligible(mc, entity, entities))
                entities.put(entity, new Target(sync.position().endPosition(), sync.yRot(), sync.xRot()));
        } else if (packet instanceof ClientboundTeleportEntityPacket teleport) {
            Entity entity = mc.level.getEntity(teleport.id());
            if (entity != null && !removed.contains(teleport.id()) && eligible(mc, entity, entities)) {
                var old = entities.get(entity);
                var base = old == null ? net.minecraft.world.entity.PositionMoveRotation.of(entity)
                        : new net.minecraft.world.entity.PositionMoveRotation(old.position(), Vec3.ZERO, old.yaw(), old.pitch());
                var absolute = net.minecraft.world.entity.PositionMoveRotation.calculateAbsolute(base, teleport.change(), teleport.relatives());
                entities.put(entity, new Target(absolute.position(), absolute.yRot(), absolute.xRot()));
            }
        } else if (packet instanceof ClientboundMoveEntityPacket move && (move.hasPosition() || move.hasRotation())) {
            Entity entity = move.getEntity(mc.level);
            if (entity != null && !removed.contains(entity.getId()) && eligible(mc, entity, entities)) {
                Target old = entities.get(entity);
                var codec = new VecDeltaCodec();
                codec.setBase(old == null ? entity.getPositionCodec().getBase() : old.position());
                var pos = move.hasPosition() ? move.getPositionDelta().decode(codec).endPosition() : codec.getBase();
                entities.put(entity, new Target(pos, move.hasRotation() ? move.getYRot() : entity.getYRot(),
                        move.hasRotation() ? move.getXRot() : entity.getXRot()));
            }
        } else if (packet instanceof ClientboundBlockUpdatePacket update) {
            putBlock(mc, blocks, update.getPos(), update.getBlockState());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket update) {
            update.runUpdates((pos, block) -> {
                putBlock(mc, blocks, pos, block);
            });
        }
    }
}

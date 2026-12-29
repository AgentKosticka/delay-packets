package com.agentkosticka.mixin;

import com.agentkosticka.GhostRenderState;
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

    @Inject(method = "extractVisibleEntities", at = @At("TAIL"))
    private void pending(Camera camera, Frustum frustum, DeltaTracker time, LevelRenderState state, CallbackInfo ci) {
        PendingBlocks.reset(state);
        Minecraft client = Minecraft.getInstance();
        var queued = PendingView.packets(client);
        if (!PendingView.allowed(client) || queued.isEmpty()) {
            delayPackets$motions.clear(); delayPackets$frameTime = 0; return;
        }
        long now = System.nanoTime();
        double dt = delayPackets$frameTime == 0 ? 0.05 : Math.min(0.1, (now - delayPackets$frameTime) / 1e9);
        delayPackets$frameTime = now;
        double blend = 1 - Math.exp(-dt * 22);
        Map<Entity, Target> entities = new LinkedHashMap<>();
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (var packet : queued) collect(client, packet, entities, blocks);
        delayPackets$motions.keySet().retainAll(entities.keySet());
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
            GhostRenderState.mark(ghost);
            state.entityRenderStates.add(ghost);
        }
        // Actual baked geometry for changed blocks, with depth-tested fallback markers.
        try (var collector = ((LevelExtractor)(Object)this).collectPerFrameMainThreadGizmos()) {
            for (var box : nonLiving) Gizmos.cuboid(box, GizmoStyle.strokeAndFill(0x809ed6ff, 1, 0x809ed6ff));
            for (var entry : blocks.entrySet()) {
                BlockPos pos = entry.getKey(); Vec3 center = Vec3.atCenterOf(pos);
                if (center.distanceToSqr(eye) > 48*48 || !client.level.hasChunkAt(pos)
                        || client.level.getBlockState(pos) == entry.getValue()
                        || !visible(client, eye, center, pos)) continue;
                if (PendingBlocks.extract(client, state, pos, entry.getValue())) continue;
                Gizmos.cuboid(new AABB(pos).inflate(0.003), GizmoStyle.strokeAndFill(
                        0x809ed6ff, 1, entry.getValue().isAir() ? 0x80e08787 : 0x809ed6ff));
            }
        }
    }

    private static boolean visible(Minecraft mc, Vec3 eye, Vec3 target, BlockPos allowEnd) {
        var hit = mc.level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS || (allowEnd != null && allowEnd.equals(hit.getBlockPos()));
    }

    private static void collect(Minecraft mc, Packet<?> packet, Map<Entity, Target> entities, Map<BlockPos, BlockState> blocks) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            for (var child : bundle.subPackets()) collect(mc, child, entities, blocks);
        } else if (packet instanceof ClientboundEntityPositionSyncPacket sync && sync.hasPosition()) {
            Entity entity = mc.level.getEntity(sync.id());
            if (entity != null && (entities.containsKey(entity) || entities.size() < 128))
                entities.put(entity, new Target(sync.position().endPosition(), sync.yRot(), sync.xRot()));
        } else if (packet instanceof ClientboundMoveEntityPacket move && move.hasPosition()) {
            Entity entity = move.getEntity(mc.level);
            if (entity != null && (entities.containsKey(entity) || entities.size() < 128)) {
                Target old = entities.get(entity);
                var codec = new VecDeltaCodec();
                codec.setBase(old == null ? entity.getPositionCodec().getBase() : old.position());
                var pos = move.getPositionDelta().decode(codec).endPosition();
                entities.put(entity, new Target(pos, move.hasRotation() ? move.getYRot() : entity.getYRot(),
                        move.hasRotation() ? move.getXRot() : entity.getXRot()));
            }
        } else if (packet instanceof ClientboundBlockUpdatePacket update) {
            if (blocks.containsKey(update.getPos()) || blocks.size() < 256)
                blocks.put(update.getPos().immutable(), update.getBlockState());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket update) {
            update.runUpdates((pos, block) -> {
                if (blocks.containsKey(pos) || blocks.size() < 256) blocks.put(pos.immutable(), block);
            });
        }
    }
}

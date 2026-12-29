package com.agentkosticka.mixin;

import com.agentkosticka.GhostRenderState;
import com.agentkosticka.GhostAppearance;
import com.agentkosticka.PendingView;
import com.agentkosticka.PendingBlocks;
import com.agentkosticka.PendingMotion;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.PositionPath;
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
    @Unique private final Map<Entity, PendingMotion> delayPackets$motions = new java.util.IdentityHashMap<>();
    @Unique private java.util.List<Packet<?>> delayPackets$lastSnapshot = java.util.List.of();
    @Unique private final Map<Entity, PendingMotion.Target> delayPackets$entities = new LinkedHashMap<>();
    @Unique private final Map<BlockPos, BlockState> delayPackets$blocks = new LinkedHashMap<>();

    @Unique private void delayPackets$clear() {
        delayPackets$motions.clear(); delayPackets$entities.clear(); delayPackets$blocks.clear();
        delayPackets$lastSnapshot = java.util.List.of();
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void levelChanged(net.minecraft.client.multiplayer.ClientLevel next, CallbackInfo ci) {
        delayPackets$clear();
        PendingView.clear();
        PendingBlocks.clear();
    }

    @Inject(method = "extractVisibleEntities", at = @At("TAIL"))
    private void pending(Camera camera, Frustum frustum, DeltaTracker time, LevelRenderState state, CallbackInfo ci) {
        PendingBlocks.reset(state);
        Minecraft client = Minecraft.getInstance();
        var queued = PendingView.aligned(client, () ->
                ((ClientReadQueueAccess)(Object)client.packetProcessor()).delayPackets$queuedReads().isEmpty());
        if (queued != null && queued.isEmpty()) { delayPackets$clear(); return; }
        if (queued != null && queued != delayPackets$lastSnapshot) {
            delayPackets$lastSnapshot = queued;
            delayPackets$entities.clear(); delayPackets$blocks.clear();
            var removed = new java.util.HashSet<Integer>();
            for (var packet : queued) collect(client, packet, delayPackets$entities, delayPackets$blocks, removed);
            delayPackets$motions.keySet().retainAll(delayPackets$entities.keySet());
        }
        int alpha = GhostAppearance.serverAlpha();
        Vec3 eye = camera.position();
        float partial = time.getGameTimeDeltaPartialTick(true);
        float ticks = client.isPaused() ? 0 : time.getGameTimeDeltaTicks();
        var nonLiving = new java.util.ArrayList<AABB>();
        for (var entry : delayPackets$entities.entrySet()) {
            var entity = entry.getKey(); var target = entry.getValue();
            if (entity == client.player || entity.isInvisible() || entity.isRemoved()) continue;
            Vec3 actual = entity.getPosition(partial);
            var motion = delayPackets$motions.computeIfAbsent(entity, key -> {
                float phase = key instanceof LivingEntity living ? living.walkAnimation.position(partial) : 0;
                float speed = key instanceof LivingEntity living ? living.walkAnimation.speed(partial) : 0;
                return new PendingMotion(actualAim(key, partial), key.getType().updateInterval(), phase, speed,
                        key.tickCount + partial);
            });
            motion.observe(target);
            motion.advance(ticks);
            var aim = motion.aim();
            Vec3 position = aim.position();
            if (actual.distanceToSqr(position) < 0.01 || eye.distanceToSqr(position) > 64*64) continue;
            AABB actualBox = entity.getBoundingBox().move(actual.subtract(entity.position()));
            AABB box = actualBox.move(position.subtract(actual));
            if (!frustum.isVisible(box) || !frustum.isVisible(actualBox)
                    || !visible(client, eye, actualBox.getCenter(), null)
                    || !visible(client, eye, box.getCenter(), null)) continue;
            if (!(entity instanceof LivingEntity)) { nonLiving.add(box); continue; }
            EntityRenderState ghost = client.getEntityRenderDispatcher().getRenderer(entity).createRenderState(entity, partial);
            if (!(ghost instanceof LivingEntityRenderState living)) continue;
            ghost.x = position.x; ghost.y = position.y; ghost.z = position.z;
            ghost.ageInTicks = motion.age();
            ghost.distanceToCameraSq = eye.distanceToSqr(position);
            living.walkAnimationSpeed = motion.speed();
            living.walkAnimationPos = motion.phase();
            living.bodyRot = aim.yaw();
            living.yRot = Mth.wrapDegrees(aim.headYaw() - aim.yaw());
            living.xRot = aim.pitch();
            living.hasRedOverlay |= motion.hurt();
            if (living instanceof ArmedEntityRenderState armed && target.swing() != null) {
                armed.currentSwing = motion.swing();
                armed.swingAnimation = motion.swingProgress();
            }
            GhostRenderState.mark(ghost, alpha);
            state.entityRenderStates.add(ghost);
        }
        // Depth-tested baked geometry plus markers for changes that would otherwise overlap the old block.
        try (var collector = ((LevelExtractor)(Object)this).collectPerFrameMainThreadGizmos()) {
            for (var box : nonLiving) Gizmos.cuboid(box, GizmoStyle.strokeAndFill(GhostAppearance.tint(0x9ed6ff, alpha), 1, GhostAppearance.tint(0x9ed6ff, alpha)));
            for (var entry : delayPackets$blocks.entrySet()) {
                BlockPos pos = entry.getKey(); Vec3 center = Vec3.atCenterOf(pos);
                if (center.distanceToSqr(eye) > 48*48 || !client.level.hasChunkAt(pos)
                        || !frustum.isVisible(new AABB(pos))
                        || !visible(client, eye, center, pos)) continue;
                BlockState old = client.level.getBlockState(pos), next = entry.getValue();
                if (old == next) continue;
                boolean drawn = PendingBlocks.extract(client, state, pos, next, alpha);
                if (!drawn || !old.isAir()) {
                    int color = GhostAppearance.tint(next.isAir() ? 0xe08787 : 0x9ed6ff, alpha);
                    Gizmos.cuboid(new AABB(pos).inflate(0.012), GizmoStyle.strokeAndFill(color, 1,
                            drawn ? 0 : GhostAppearance.tint(next.isAir() ? 0xe08787 : 0x9ed6ff, Math.max(1, alpha/3))));
                }
            }
        }
    }

    private static PendingMotion.Aim actualAim(Entity entity, float partial) {
        float head = entity instanceof LivingEntity living ? Mth.rotLerp(partial, living.yHeadRotO, living.yHeadRot)
                : entity.getYHeadRot();
        float body = entity instanceof LivingEntity living ? Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot)
                : Mth.rotLerp(partial, entity.yRotO, entity.getYRot());
        return new PendingMotion.Aim(entity.getPosition(partial), body,
                Mth.lerp(partial, entity.xRotO, entity.getXRot()), head);
    }

    private static boolean eligible(Minecraft mc, Entity entity, Map<Entity, PendingMotion.Target> entities) {
        return entity != mc.player && !entity.isInvisible() && !entity.isRemoved()
                && entity.position().distanceToSqr(mc.player.position()) <= 80 * 80
                && (entities.containsKey(entity) || entities.size() < 128);
    }

    private static PendingMotion.Target begin(Entity entity) {
        return new PendingMotion.Target(new PendingMotion.Aim(entity.getPositionCodec().getBase(),
                entity.getYRot(), entity.getXRot(), entity.getYHeadRot()));
    }

    private static void putBlock(Minecraft mc, Map<BlockPos, BlockState> blocks, BlockPos pos, BlockState state) {
        if (Vec3.atCenterOf(pos).distanceToSqr(mc.player.position()) > 64 * 64 || !mc.level.hasChunkAt(pos)) return;
        if (blocks.size() >= 256 && !blocks.containsKey(pos)) blocks.remove(blocks.keySet().iterator().next());
        blocks.remove(pos);
        blocks.put(pos.immutable(), state);
    }

    private static boolean visible(Minecraft mc, Vec3 eye, Vec3 target, BlockPos allowEnd) {
        var hit = mc.level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS || (allowEnd != null && allowEnd.equals(hit.getBlockPos()));
    }

    private static void collect(Minecraft mc, Packet<?> packet, Map<Entity, PendingMotion.Target> entities,
                                Map<BlockPos, BlockState> blocks, java.util.Set<Integer> removed) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            for (var child : bundle.subPackets()) collect(mc, child, entities, blocks, removed);
        } else if (packet instanceof ClientboundRemoveEntitiesPacket removal) {
            for (int id : removal.entityIds()) { removed.add(id); entities.remove(mc.level.getEntity(id)); }
        } else if (packet instanceof ClientboundEntityPositionSyncPacket sync && sync.hasPosition()) {
            Entity entity = mc.level.getEntity(sync.id());
            if (entity != null && !removed.contains(sync.id()) && eligible(mc, entity, entities)) {
                var old = entities.getOrDefault(entity, begin(entity));
                var aim = new PendingMotion.Aim(sync.position().endPosition(), sync.yRot(), sync.xRot(), sync.yHeadRot());
                boolean snap = old.aim().position().distanceToSqr(aim.position()) > 64*64;
                entities.put(entity, old.move(aim, sync.position(), packet, snap));
            }
        } else if (packet instanceof ClientboundTeleportEntityPacket teleport) {
            Entity entity = mc.level.getEntity(teleport.id());
            if (entity != null && !removed.contains(teleport.id()) && eligible(mc, entity, entities)) {
                var old = entities.getOrDefault(entity, begin(entity));
                var aim = old.aim();
                var base = new PositionMoveRotation(aim.position(), Vec3.ZERO, aim.yaw(), aim.pitch());
                var absolute = PositionMoveRotation.calculateAbsolute(base, teleport.change(), teleport.relatives());
                var next = new PendingMotion.Aim(absolute.position(), absolute.yRot(), absolute.xRot(), absolute.yRot());
                entities.put(entity, old.move(next, PositionPath.of(next.position()), packet, true));
            }
        } else if (packet instanceof ClientboundMoveEntityPacket move && (move.hasPosition() || move.hasRotation())) {
            Entity entity = move.getEntity(mc.level);
            if (entity != null && !removed.contains(entity.getId()) && eligible(mc, entity, entities)) {
                var old = entities.getOrDefault(entity, begin(entity));
                var aim = old.aim();
                var codec = new VecDeltaCodec();
                codec.setBase(aim.position());
                PositionPath path = move.hasPosition() ? move.getPositionDelta().decode(codec) : null;
                var next = new PendingMotion.Aim(path == null ? aim.position() : path.endPosition(),
                        move.hasRotation() ? move.getYRot() : aim.yaw(), move.hasRotation() ? move.getXRot() : aim.pitch(),
                        aim.headYaw());
                entities.put(entity, path == null ? old.rotate(next) : old.move(next, path, packet, false));
            }
        } else if (packet instanceof ClientboundRotateHeadPacket head) {
            Entity entity = head.getEntity(mc.level);
            if (entity != null && !removed.contains(entity.getId()) && eligible(mc, entity, entities)) {
                var old = entities.getOrDefault(entity, begin(entity));
                var aim = old.aim();
                entities.put(entity, old.rotate(new PendingMotion.Aim(aim.position(), aim.yaw(), aim.pitch(), head.getYHeadRot())));
            }
        } else if (packet instanceof ClientboundSwingAnimationPacket swing) {
            Entity entity = mc.level.getEntity(swing.entityId());
            if (entity != null && !removed.contains(entity.getId()) && eligible(mc, entity, entities))
                entities.put(entity, entities.getOrDefault(entity, begin(entity)).swing(swing));
        } else if (packet instanceof ClientboundHurtAnimationPacket hurt) {
            Entity entity = mc.level.getEntity(hurt.id());
            if (entity != null && !removed.contains(entity.getId()) && eligible(mc, entity, entities))
                entities.put(entity, entities.getOrDefault(entity, begin(entity)).hurt(hurt));
        } else if (packet instanceof ClientboundDamageEventPacket hurt) {
            Entity entity = mc.level.getEntity(hurt.entityId());
            if (entity != null && !removed.contains(entity.getId()) && eligible(mc, entity, entities))
                entities.put(entity, entities.getOrDefault(entity, begin(entity)).hurt(hurt));
        } else if (packet instanceof ClientboundBlockUpdatePacket update) {
            putBlock(mc, blocks, update.getPos(), update.getBlockState());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket update) {
            update.runUpdates((pos, block) -> putBlock(mc, blocks, pos, block));
        }
    }
}

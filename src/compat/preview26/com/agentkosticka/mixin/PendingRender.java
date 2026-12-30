package com.agentkosticka.mixin;

import com.agentkosticka.GhostRenderState;
import com.agentkosticka.GhostAppearance;
import com.agentkosticka.GhostAppearance.ServerCategory;
import com.agentkosticka.PendingView;
import com.agentkosticka.PendingBlocks;
import com.agentkosticka.PendingBlockPrediction;
import com.agentkosticka.PendingMotion;
import com.agentkosticka.PendingSpawn;
import com.agentkosticka.PendingDeath;
import com.agentkosticka.SpawnPreview;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PositionMoveRotation;
// @since 26.3
import net.minecraft.world.entity.PositionPath;
// @end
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

    @Unique private final Map<Entity, PendingSpawn> delayPackets$dropStates = new java.util.IdentityHashMap<>();
    @Unique private final Map<Integer, SpawnPreview> delayPackets$spawns = new LinkedHashMap<>();
    @Unique private final Map<Packet<?>, PendingMotion> delayPackets$spawnMotions = new java.util.IdentityHashMap<>();
    @Unique private final java.util.Set<Integer> delayPackets$invisible = new java.util.HashSet<>();

    @Unique private void delayPackets$clear() {
        delayPackets$motions.clear(); delayPackets$entities.clear(); delayPackets$blocks.clear();
        delayPackets$spawns.clear(); delayPackets$spawnMotions.clear(); delayPackets$invisible.clear(); delayPackets$dropStates.clear();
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
        if (!PendingView.allowed(client)) { delayPackets$clear(); return; }
        if (queued != null && queued.isEmpty()) { delayPackets$clear(); }
        else if (queued != null && queued != delayPackets$lastSnapshot) {
            delayPackets$lastSnapshot = queued;
            delayPackets$entities.clear(); delayPackets$blocks.clear();
            delayPackets$spawns.clear(); delayPackets$invisible.clear(); delayPackets$dropStates.clear();
            var removed = new java.util.HashSet<Integer>();
            for (var packet : queued) collect(client, packet, delayPackets$entities, delayPackets$blocks,
                    delayPackets$spawns, delayPackets$dropStates, delayPackets$invisible, removed);
            delayPackets$motions.keySet().retainAll(delayPackets$entities.keySet());
            var activeSpawns = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Packet<?>, Boolean>());
            for (var spawn : delayPackets$spawns.values()) activeSpawns.add(spawn.packet());
            delayPackets$spawnMotions.keySet().retainAll(activeSpawns);
        }
        Vec3 eye = camera.position();
        float partial = time.getGameTimeDeltaPartialTick(true);
        float ticks = client.isPaused() ? 0 : time.getGameTimeDeltaTicks();
        var markers = new java.util.ArrayList<Map.Entry<AABB, Integer>>();
        for (var entry : delayPackets$entities.entrySet()) {
            var entity = entry.getKey(); var target = entry.getValue();
            int alpha = entityAlpha(entity.getType());
            if (entity == client.player || entity.isInvisible() || entity.isRemoved() || delayPackets$invisible.contains(entity.getId())) continue;
            Vec3 actual = entity.getPosition(partial);
            var motion = delayPackets$motions.computeIfAbsent(entity, key -> {
                float phase = key instanceof LivingEntity living ? living.walkAnimation.position(partial) : 0;
                float speed = key instanceof LivingEntity living ? living.walkAnimation.speed(partial) : 0;
                return new PendingMotion(actualAim(key, partial), key.getType().updateInterval(), phase, speed,
                        key.tickCount + partial);
            });
            motion.observe(target);
            motion.advance(ticks);
            if (alpha == 0) continue;
            var aim = motion.aim();
            Vec3 position = aim.position();
            boolean pendingDeath = motion.deathTime() > 0 && entity instanceof LivingEntity live && live.deathTime <= 0;
            if ((!pendingDeath && actual.distanceToSqr(position) < 0.01) || eye.distanceToSqr(position) > 64*64) continue;
            AABB actualBox = entity.getBoundingBox().move(actual.subtract(entity.position()));
            AABB box = actualBox.move(position.subtract(actual));
            // The real mob may be outside the camera, but only the preview's own
            // interpolated bounds decide its screen visibility. Both remain depth/LOS gated.
            if (!client.level.hasChunkAt(BlockPos.containing(position)) || !frustum.isVisible(box)
                    || !visible(client, eye, actualBox.getCenter(), null)
                    || !visible(client, eye, box.getCenter(), null)) continue;
            if (isDrop(entity.getType())) {
                var drop = delayPackets$dropStates.get(entity);
                if (drop == null || !drop.visible()) continue;
                var ghost = drop.renderState(client, motion, eye);
                if (ghost == null) markers.add(Map.entry(box, alpha));
                else submit(state, ghost, motion, target, eye, alpha);
            } else if (entity instanceof LivingEntity) {
                var ghost = client.getEntityRenderDispatcher().getRenderer(entity).createRenderState(entity, partial);
                if (ghost instanceof LivingEntityRenderState) submit(state, ghost, motion, target, eye, alpha);
            } else markers.add(Map.entry(box, alpha));
        }
        // Received spawns have no ClientLevel entity yet. Render detached vanilla
        // states (or a bounded marker), never create/register/tick a game entity.
        for (var value : delayPackets$spawns.values()) {
            var spawn = value.spawn(); var target = value.target();
            int alpha = entityAlpha(spawn.type());
            if (client.level.getEntity(spawn.id()) != null || !spawn.visible()) continue;
            var motion = delayPackets$spawnMotions.computeIfAbsent(value.packet(), key ->
                    new PendingMotion(spawn.initial().aim(), spawn.type().updateInterval(), 0, 0, 0));
            motion.observe(target);
            motion.advance(ticks);
            if (alpha == 0) continue;
            Vec3 position = motion.aim().position();
            if (eye.distanceToSqr(position) > 64*64 || !client.level.hasChunkAt(BlockPos.containing(position))) continue;
            AABB box = spawn.bounds(position);
            if (!frustum.isVisible(box) || !visible(client, eye, box.getCenter(), null)) continue;
            var ghost = spawn.renderState(client, motion, eye);
            if (ghost == null) markers.add(Map.entry(box, alpha));
            else submit(state, ghost, motion, target, eye, alpha);
        }
        // Geometry and outlines are independent. If the server ghost master or
        // either category is off, never submit that category's geometry.
        int geometryAlpha = GhostAppearance.serverAlpha(ServerCategory.BLOCK_GEOMETRY);
        int outlineAlpha = GhostAppearance.serverAlpha(ServerCategory.BLOCK_OUTLINES);
// @since 26.2
        try (var collector = ((LevelExtractor)(Object)this).collectPerFrameMainThreadGizmos()) {
// @else
//|        try (var collector = ((LevelRenderer)(Object)this).collectPerFrameGizmos()) {
// @end
            for (var marker : markers) {
                int color = GhostAppearance.tint(0x9ed6ff, marker.getValue());
                Gizmos.cuboid(marker.getKey(), GizmoStyle.strokeAndFill(color, 1, color));
            }
            if (geometryAlpha > 0 || outlineAlpha > 0) for (var entry : delayPackets$blocks.entrySet()) {
                BlockPos pos = entry.getKey();
                if (!visibleBlock(client, frustum, eye, pos)) continue;
                BlockState old = client.level.getBlockState(pos), next = entry.getValue();
                if (old == next) continue;
                boolean drawn = geometryAlpha > 0 && PendingBlocks.extract(client, state, pos, next, geometryAlpha);
                if (outlineAlpha > 0) {
                    int color = blockColor(next, outlineAlpha);
                    PendingBlockPrediction.outline(pos, color, false);
                    // Match the existing fallback fill for an unavailable model/removal,
                    // but do not bring back geometry when its independent switch is off.
                    if (!drawn && geometryAlpha > 0)
                        Gizmos.cuboid(new AABB(pos).inflate(0.012), GizmoStyle.fill(blockColor(next, Math.max(1, outlineAlpha / 3))));
                }
            }
            // Own place/break predictions are already applied to the live client.
            // Compare them with native retained verified state, never assert that
            // an unsent local prediction is an authoritative server action.
            if (outlineAlpha > 0 && PendingView.predictionActive(client)) {
                for (var prediction : PendingBlockPrediction.snapshot(client, true)) {
                    BlockPos pos = prediction.pos();
                    if (!visibleBlock(client, frustum, eye, pos)) continue;
                    BlockState received = delayPackets$blocks.get(pos);
                    if (received != null && received != prediction.predictedState()) continue; // queued server correction already drawn above
                    PendingBlockPrediction.outline(pos, blockColor(prediction.predictedState(), outlineAlpha),
                            received == null);
                }
            }
        }
    }

    private static boolean visibleBlock(Minecraft client, Frustum frustum, Vec3 eye, BlockPos pos) {
        Vec3 center = Vec3.atCenterOf(pos);
        return center.distanceToSqr(eye) <= 48 * 48 && client.level.hasChunkAt(pos)
                && frustum.isVisible(new AABB(pos)) && visible(client, eye, center, pos);
    }

    private static int blockColor(BlockState state, int alpha) {
        return GhostAppearance.tint(state.isAir() ? 0xe08787 : 0x9ed6ff, alpha);
    }

    private static boolean isDrop(EntityType<?> type) { return type == EntityTypes.ITEM || type == EntityTypes.EXPERIENCE_ORB; }

    private static int entityAlpha(EntityType<?> type) {
        return GhostAppearance.serverAlpha(type == EntityTypes.ITEM ? ServerCategory.ITEMS
                : type == EntityTypes.EXPERIENCE_ORB ? ServerCategory.EXPERIENCE : ServerCategory.ENTITIES);
    }

    private static void submit(LevelRenderState state, EntityRenderState ghost, PendingMotion motion,
                               PendingMotion.Target target, Vec3 eye, int alpha) {
        var aim = motion.aim(); Vec3 position = aim.position();
        ghost.x = position.x; ghost.y = position.y; ghost.z = position.z;
        ghost.ageInTicks = motion.age();
        ghost.distanceToCameraSq = eye.distanceToSqr(position);
        if (ghost instanceof LivingEntityRenderState living) {
            living.walkAnimationSpeed = motion.speed();
            living.walkAnimationPos = motion.phase();
            living.bodyRot = aim.yaw();
            living.yRot = Mth.wrapDegrees(aim.headYaw() - aim.yaw());
            living.xRot = aim.pitch();
            living.deathTime = Math.max(living.deathTime, motion.deathTime());
            living.hasRedOverlay |= motion.hurt() || motion.deathTime() > 0;
            if (living instanceof ArmedEntityRenderState armed && target.swing() != null) {
// @since 26.3
                armed.currentSwing = motion.swing();
// @else
//|                armed.attackArm = motion.swing() == net.minecraft.world.InteractionHand.OFF_HAND ? armed.mainArm.getOpposite() : armed.mainArm;
// @end
// @since 26.3
                armed.swingAnimation = motion.swingProgress();
// @else
//|                armed.attackTime = motion.swingProgress();
// @end
            }
        }
        GhostRenderState.mark(ghost, alpha);
        state.entityRenderStates.add(ghost);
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

    private static int packetEntityId(Packet<?> packet) {
        if (packet instanceof ClientboundEntityPositionSyncPacket sync) return sync.id();
        if (packet instanceof ClientboundTeleportEntityPacket teleport) return teleport.id();
        if (packet instanceof ClientboundMoveEntityPacket move) return ((MoveEntityIdAccess)(Object)move).delayPackets$id();
        if (packet instanceof ClientboundRotateHeadPacket head) return ((RotateHeadIdAccess)(Object)head).delayPackets$id();
// @since 26.3
        if (packet instanceof ClientboundSwingAnimationPacket swing) return swing.entityId();
// @else
//|        if (packet instanceof ClientboundAnimatePacket swing) return swing.getId();
// @end
        if (packet instanceof ClientboundHurtAnimationPacket hurt) return hurt.id();
        if (packet instanceof ClientboundDamageEventPacket hurt) return hurt.entityId();
        if (packet instanceof ClientboundEntityEventPacket event && PendingDeath.isDeath(event)) return PendingDeath.entityId(event);
        if (packet instanceof ClientboundSetEntityDataPacket data) return data.id();
// @since 26.4
        if (packet instanceof ClientboundTakeItemEntityPacket take) return take.itemId();
// @else
//|        if (packet instanceof ClientboundTakeItemEntityPacket take) return take.getItemId();
// @end
        return Integer.MIN_VALUE;
    }

    private static PendingMotion.Target changed(Packet<?> packet, PendingMotion.Target old, boolean living) {
        var aim = old.aim();
        if (packet instanceof ClientboundEntityPositionSyncPacket sync) {
// @since 26.3
            var next = new PendingMotion.Aim(sync.hasPosition() ? sync.position().endPosition() : aim.position(),
// @since 26.4
                    sync.yRot(), sync.xRot(), sync.yHeadRot());
// @else
//|                    sync.yRot(), sync.xRot(), aim.headYaw());
// @end
            if (!sync.hasPosition()) return old.rotate(next);
            return old.move(next, sync.position(), packet, aim.position().distanceToSqr(next.position()) > 64*64);
// @else
//|            var pos = sync.values();
//|            var next = new PendingMotion.Aim(pos.position(), pos.yRot(), pos.xRot(), aim.headYaw());
//|            return old.move(next, pos.position(), packet, aim.position().distanceToSqr(next.position()) > 64*64);
// @end
        } else if (packet instanceof ClientboundTeleportEntityPacket teleport) {
            var base = new PositionMoveRotation(aim.position(), Vec3.ZERO, aim.yaw(), aim.pitch());
            var absolute = PositionMoveRotation.calculateAbsolute(base, teleport.change(), teleport.relatives());
            var next = new PendingMotion.Aim(absolute.position(), absolute.yRot(), absolute.xRot(), absolute.yRot());
// @since 26.3
            return old.move(next, PositionPath.of(next.position()), packet, true);
// @else
//|            return old.move(next, next.position(), packet, true);
// @end
        } else if (packet instanceof ClientboundMoveEntityPacket move && (move.hasPosition() || move.hasRotation())) {
            var codec = new VecDeltaCodec(); codec.setBase(aim.position());
// @since 26.3
            PositionPath path = move.hasPosition() ? move.getPositionDelta().decode(codec) : null;
            var next = new PendingMotion.Aim(path == null ? aim.position() : path.endPosition(),
// @else
//|            Vec3 path = move.hasPosition() ? codec.decode(move.getXa(), move.getYa(), move.getZa()) : null;
//|            var next = new PendingMotion.Aim(path == null ? aim.position() : path,
// @end
                    move.hasRotation() ? move.getYRot() : aim.yaw(), move.hasRotation() ? move.getXRot() : aim.pitch(),
                    aim.headYaw());
            return path == null ? old.rotate(next) : old.move(next, path, packet, false);
        } else if (packet instanceof ClientboundRotateHeadPacket head) {
            return old.rotate(new PendingMotion.Aim(aim.position(), aim.yaw(), aim.pitch(), head.getYHeadRot()));
        } else if (packet instanceof ClientboundSwingAnimationPacket swing) {
// @since 26.3
            return old.swing(swing);
// @else
//|            return swing.getAction() == ClientboundAnimatePacket.SWING_MAIN_HAND ||
//|                    swing.getAction() == ClientboundAnimatePacket.SWING_OFF_HAND ? old.swing(swing) : old;
// @end
        } else if (packet instanceof ClientboundHurtAnimationPacket || packet instanceof ClientboundDamageEventPacket) {
            return old.hurt(packet);
        } else if (living && packet instanceof ClientboundEntityEventPacket event && PendingDeath.isDeath(event)) {
            return old.die(packet);
        } else if (living && packet instanceof ClientboundSetEntityDataPacket data) {
            Boolean death = PendingDeath.healthChange(data);
            if (death != null) return death ? old.die(packet) : old.revive();
        }
        return old;
    }

    private static void collect(Minecraft mc, Packet<?> packet, Map<Entity, PendingMotion.Target> entities,
                                Map<BlockPos, BlockState> blocks, Map<Integer, SpawnPreview> spawns,
                                Map<Entity, PendingSpawn> drops, java.util.Set<Integer> invisible, java.util.Set<Integer> removed) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            for (var child : bundle.subPackets()) collect(mc, child, entities, blocks, spawns, drops, invisible, removed);
            return;
        }
        if (packet instanceof ClientboundRemoveEntitiesPacket removal) {
// @since 26.3
            for (int id : removal.entityIds()) {
// @else
//|            for (int id : removal.getEntityIds()) {
// @end
                removed.add(id); var entity = mc.level.getEntity(id); entities.remove(entity); drops.remove(entity); spawns.remove(id); invisible.remove(id);
            }
            return;
        }
        if (packet instanceof ClientboundAddEntityPacket add) {
            if (mc.level.getEntity(add.getId()) == null && entities.size() + spawns.size() < 128
                    && PendingSpawn.isPreviewType(add.getType())
                    && new Vec3(add.getX(), add.getY(), add.getZ()).distanceToSqr(mc.player.position()) <= 80*80) {
                var spawn = new PendingSpawn(add);
                removed.remove(add.getId()); invisible.remove(add.getId());
                spawns.put(add.getId(), new SpawnPreview(add, spawn, spawn.initial()));
            }
            return;
        }
        if (packet instanceof ClientboundBlockUpdatePacket update) {
            putBlock(mc, blocks, update.getPos(), update.getBlockState()); return;
        }
        if (packet instanceof ClientboundSectionBlocksUpdatePacket update) {
            update.runUpdates((pos, block) -> putBlock(mc, blocks, pos, block)); return;
        }
        int id = packetEntityId(packet);
        if (id == Integer.MIN_VALUE || removed.contains(id)) return;
        var entity = mc.level.getEntity(id);
        if (entity != null) {
            if (!eligible(mc, entity, entities) || (entities.size() + spawns.size() >= 128 && !entities.containsKey(entity))) return;
            if (packet instanceof ClientboundSetEntityDataPacket data) {
                Boolean hidden = PendingSpawn.invisibilityChange(data);
                if (hidden != null) { if (hidden) invisible.add(id); else invisible.remove(id); }
            }
            var old = entities.getOrDefault(entity, begin(entity));
            var next = changed(packet, old, entity instanceof LivingEntity);
            if (isDrop(entity.getType())) {
                var drop = drops.computeIfAbsent(entity, PendingSpawn::forExisting);
                if (drop != null) {
                    if (packet instanceof ClientboundSetEntityDataPacket data) drop.metadata(data);
// @since 26.4
                    if (packet instanceof ClientboundTakeItemEntityPacket take) drop.take(take.amount());
// @else
//|                    if (packet instanceof ClientboundTakeItemEntityPacket take) drop.take(take.getAmount());
// @end
                }
            }
            if (next != old || entities.containsKey(entity) || invisible.contains(id)
                    || (drops.containsKey(entity) && (packet instanceof ClientboundSetEntityDataPacket || packet instanceof ClientboundTakeItemEntityPacket)))
                entities.put(entity, next);
        } else {
            var spawn = spawns.get(id);
            if (spawn == null) return;
            if (packet instanceof ClientboundSetEntityDataPacket data) spawn.spawn().metadata(data);
// @since 26.4
            if (packet instanceof ClientboundTakeItemEntityPacket take) spawn.spawn().take(take.amount());
// @else
//|            if (packet instanceof ClientboundTakeItemEntityPacket take) spawn.spawn().take(take.getAmount());
// @end
            spawns.put(id, new SpawnPreview(spawn.packet(), spawn.spawn(), changed(packet, spawn.target(), spawn.spawn().mob())));
        }
    }
}

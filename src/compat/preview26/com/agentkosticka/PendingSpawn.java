package com.agentkosticka;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.chicken.ChickenVariant;
import net.minecraft.world.entity.animal.chicken.ChickenVariants;
import net.minecraft.world.entity.animal.cow.CowVariant;
import net.minecraft.world.entity.animal.cow.CowVariants;
import net.minecraft.world.entity.animal.feline.CatVariant;
import net.minecraft.world.entity.animal.pig.PigVariant;
import net.minecraft.world.entity.animal.pig.PigVariants;
import net.minecraft.world.entity.animal.wolf.WolfVariant;
// @since 26.2
import net.minecraft.world.entity.monster.cubemob.AbstractCubeMob;
// @else
//|import net.minecraft.world.entity.monster.Slime;
// @end
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/** A received spawn whose entity is not in the live ClientLevel yet.
 * This holds only receipt-derived data; it never creates, registers or ticks an entity.
 * PendingRender owns the bounded per-snapshot lifetime and visibility/LOS culling. */
public final class PendingSpawn {
    // These standard vanilla renderer states have safe constructor defaults; models
    // with unavailable or complex variant/equipment inputs use the bounding marker.
    private static final Set<EntityType<?>> MODEL_TYPES = Set.of(
            EntityTypes.PIG, EntityTypes.COW, EntityTypes.CHICKEN, EntityTypes.SHEEP,
            EntityTypes.ZOMBIE, EntityTypes.HUSK, EntityTypes.DROWNED,
            EntityTypes.SKELETON, EntityTypes.STRAY, EntityTypes.WITHER_SKELETON,
            EntityTypes.CREEPER, EntityTypes.SPIDER, EntityTypes.CAVE_SPIDER,
            EntityTypes.SLIME, EntityTypes.MAGMA_CUBE, EntityTypes.IRON_GOLEM,
            EntityTypes.SNOW_GOLEM, EntityTypes.RABBIT, EntityTypes.CAT, EntityTypes.WOLF,
            EntityTypes.OCELOT, EntityTypes.FOX, EntityTypes.ENDERMAN,
            EntityTypes.BLAZE, EntityTypes.SILVERFISH, EntityTypes.ENDERMITE);
    private static final Set<EntityType<?>> BABY_TYPES = Set.of(
            EntityTypes.PIG, EntityTypes.COW, EntityTypes.CHICKEN, EntityTypes.SHEEP,
            EntityTypes.ZOMBIE, EntityTypes.HUSK, EntityTypes.DROWNED,
            EntityTypes.RABBIT, EntityTypes.CAT, EntityTypes.WOLF,
            EntityTypes.OCELOT, EntityTypes.FOX);

    private final int id;
    private final EntityType<?> type;
    private final PendingMotion.Aim spawn;
    private boolean invisible, baby, sheared;
    private ItemStack item = ItemStack.EMPTY;
    private int orbValue;
    private Pose pose = Pose.STANDING;
    private int size = 1;
    private DyeColor woolColor = DyeColor.WHITE;
    private PigVariant pigVariant;
    private CowVariant cowVariant;
    private ChickenVariant chickenVariant;
    private CatVariant catVariant;
    private WolfVariant wolfVariant;

    public PendingSpawn(ClientboundAddEntityPacket packet) {
        id = packet.getId();
        type = packet.getType();
        spawn = new PendingMotion.Aim(new Vec3(packet.getX(), packet.getY(), packet.getZ()),
                packet.getYRot(), packet.getXRot(), packet.getYHeadRot());
    }

    private PendingSpawn(Entity entity) {
        id = entity.getId(); type = entity.getType();
        spawn = new PendingMotion.Aim(entity.getPositionCodec().getBase(),
                entity.getYRot(), entity.getXRot(), entity.getYHeadRot());
        invisible = entity.isInvisible();
        if (entity instanceof ItemEntity drop) item = drop.getItem().copy();
        if (entity instanceof ExperienceOrb xp) orbValue = xp.getValue();
    }

    public static PendingSpawn forExisting(Entity entity) { return new PendingSpawn(entity); }
    public static boolean isDropType(EntityType<?> type) {
        return type == EntityTypes.ITEM || type == EntityTypes.EXPERIENCE_ORB;
    }
    public static boolean isPreviewType(EntityType<?> type) { return isMobType(type) || isDropType(type); }
    public void take(int amount) {
        if (type == EntityTypes.ITEM && amount > 0 && !item.isEmpty()) item.shrink(Math.min(amount,item.getCount()));
    }

    public int id() { return id; }
    public EntityType<?> type() { return type; }
    public PendingMotion.Target initial() { return new PendingMotion.Target(spawn); }
    public boolean visible() { return !invisible && (type != EntityTypes.ITEM || !item.isEmpty()); }
    public boolean mob() { return isMobType(type); }

    /** Marker fallback covers ordinary living mob categories, not players or utility entities. */
    public static boolean isMobType(EntityType<?> type) {
        return type.getCategory() != MobCategory.MISC || type == EntityTypes.IRON_GOLEM
                || type == EntityTypes.SNOW_GOLEM || type == EntityTypes.VILLAGER
                || type == EntityTypes.WANDERING_TRADER || type == EntityTypes.COPPER_GOLEM;
    }

    // Static access only: no constructor or instance of these abstract classes is
    // used. Read the actual protected vanilla keys instead of guessing metadata ids.
    private abstract static class EntityKeys extends Entity {
        private EntityKeys(EntityType<?> type, Level level) { super(type, level); }
        static EntityDataAccessor<Byte> flags() { return DATA_SHARED_FLAGS_ID; }
        static EntityDataAccessor<Pose> pose() { return DATA_POSE; }
    }

// @since 26.2
    private abstract static class CubeKeys extends AbstractCubeMob {
        private CubeKeys(EntityType<? extends AbstractCubeMob> type, Level level) { super(type, level); }
        static EntityDataAccessor<Integer> size() { return ID_SIZE; }
    }
// @else
//|    private static class CubeKeys {
//|        static EntityDataAccessor<Integer> size() { return com.agentkosticka.mixin.SlimeSizeAccess.delayPackets$size(); }
//|    }
// @end

    private abstract static class OrbKeys extends ExperienceOrb {
        private OrbKeys(EntityType<? extends ExperienceOrb> type, Level level) { super(type, level); }
        static EntityDataAccessor<Integer> value() { return DATA_VALUE; }
    }

    private static boolean matches(SynchedEntityData.DataValue<?> item, EntityDataAccessor<?> key) {
        return item.id() == key.id() && item.serializer() == key.serializer();
    }

    /** Nullable: no shared flag update was received. Vanilla Entity.isInvisible uses shared bit 5. */
    public static Boolean invisibilityChange(ClientboundSetEntityDataPacket packet) {
        Boolean result = null;
        for (var item : packet.packedItems()) {
            if (matches(item, EntityKeys.flags()) && item.value() instanceof Byte flags)
                result = (flags & (1 << 5)) != 0;
        }
        return result;
    }

    public void metadata(ClientboundSetEntityDataPacket packet) {
        if (packet.id() != id) return;
        Boolean hidden = invisibilityChange(packet);
        if (hidden != null) invisible = hidden;
        for (var item : packet.packedItems()) {
            if (type == EntityTypes.ITEM && item.serializer() == EntityDataSerializers.ITEM_STACK
                    && item.value() instanceof ItemStack received) {
                this.item = received.copy();
            } else if (type == EntityTypes.EXPERIENCE_ORB && matches(item, OrbKeys.value())
                    && item.value() instanceof Integer received) {
                orbValue = received;
            } else if (matches(item, EntityKeys.pose()) && item.value() instanceof Pose value) {
                pose = value;
            } else if (BABY_TYPES.contains(type) && item.id() == 16
                    && item.serializer() == EntityDataSerializers.BOOLEAN && item.value() instanceof Boolean value) {
                // In 26.4.1 Entity defines 8 keys, LivingEntity 7, Mob 1:
                // the first AgeableMob / Zombie key is the baby flag. Restricted
                // to explicit compatible types rather than interpreting all booleans.
                baby = value;
            } else if (type == EntityTypes.SHEEP && item.id() == 18
                    && item.serializer() == EntityDataSerializers.BYTE && item.value() instanceof Byte value) {
                // AgeableMob defines baby and age lock before Sheep's wool byte.
                woolColor = DyeColor.byId(value & 15);
                sheared = (value & 16) != 0;
            } else if (cube() && matches(item, CubeKeys.size()) && item.value() instanceof Integer value) {
// @since 26.2
                size = Math.max(1, Math.min(value, AbstractCubeMob.MAX_SIZE));
// @else
//|                size = Math.max(1, Math.min(value, Slime.MAX_SIZE));
// @end
            } else if (item.value() instanceof Holder<?> holder) {
                if (type == EntityTypes.PIG && item.serializer() == EntityDataSerializers.PIG_VARIANT
                        && holder.value() instanceof PigVariant value) pigVariant = value;
                else if (type == EntityTypes.COW && item.serializer() == EntityDataSerializers.COW_VARIANT
                        && holder.value() instanceof CowVariant value) cowVariant = value;
                else if (type == EntityTypes.CHICKEN && item.serializer() == EntityDataSerializers.CHICKEN_VARIANT
                        && holder.value() instanceof ChickenVariant value) chickenVariant = value;
                else if (type == EntityTypes.CAT && item.serializer() == EntityDataSerializers.CAT_VARIANT
                        && holder.value() instanceof CatVariant value) catVariant = value;
                else if (type == EntityTypes.WOLF && item.serializer() == EntityDataSerializers.WOLF_VARIANT
                        && holder.value() instanceof WolfVariant value) wolfVariant = value;
            }
        }
    }

    private boolean cube() { return type == EntityTypes.SLIME || type == EntityTypes.MAGMA_CUBE; }

    private EntityDimensions dimensions() {
        return cube() ? type.getDimensions().scale(size)
                : baby ? type.getDimensions().scale(0.5f) : type.getDimensions();
    }

    public AABB bounds(Vec3 position) { return dimensions().makeBoundingBox(position); }

    /** Sprite states are made from actual received or already-delivered data, not a synthetic entity. */
    public EntityRenderState renderState(Minecraft client, PendingMotion motion, Vec3 eye) {
        if (!isDropType(type)) return render(client,motion,eye);
        if (!PendingView.allowed(client) || !visible()) return null;
        Vec3 position = motion.aim().position();
        BlockPos at = BlockPos.containing(position);
        if (!client.level.hasChunkAt(at)) return null;
        EntityRenderState state;
        if (type == EntityTypes.ITEM) {
            ItemEntityRenderState drop = new ItemEntityRenderState();
            drop.count = ItemClusterRenderState.getRenderedAmount(item.getCount());
            drop.seed = ItemClusterRenderState.getSeedForItemStack(item);
            // The real drop's random bob phase is not transmitted; use a stable visual phase.
            drop.bobOffset = ((id & 255) / 255f) * (float)(Math.PI * 2);
            try {
                client.getItemModelResolver().updateForTopItem(drop.item, item, ItemDisplayContext.GROUND,
                        client.level, null, id);
            } catch (RuntimeException unsupported) { return null; }
            if (drop.item.isEmpty()) return null;
            state = drop;
        } else {
            var orb = new ExperienceOrbRenderState();
            int[] thresholds = {3,7,17,37,73,149,307,617,1237,2477};
            while (orb.icon < thresholds.length && orbValue >= thresholds[orb.icon]) orb.icon++;
            state = orb;
        }
        state.entityType = type;
        state.x = position.x; state.y = position.y; state.z = position.z;
        state.distanceToCameraSq = eye.distanceToSqr(position);
        state.ageInTicks = motion.age();
        var dimensions = dimensions();
        state.boundingBoxWidth = dimensions.width(); state.boundingBoxHeight = dimensions.height();
        state.eyeHeight = dimensions.eyeHeight();
// @since 26.2
        state.lightCoords = LightCoordsUtil.getLightCoords(client.level, at);
// @else
//|        state.lightCoords = net.minecraft.client.renderer.LevelRenderer.getLightCoords(client.level, at);
// @end
        if (type == EntityTypes.EXPERIENCE_ORB)
            state.lightCoords = LightCoordsUtil.withBlock(state.lightCoords, Math.min(15,LightCoordsUtil.block(state.lightCoords)+7));
        return state;
    }

    /** Fresh detached state from a vanilla renderer, or null for a bounded marker.
     * Textures without a received non-default variant use that mob's ordinary
     * registry/renderer defaults; arbitrary metadata and equipment are not inferred. */
    public LivingEntityRenderState render(Minecraft client, PendingMotion motion, Vec3 eye) {
        if (!PendingView.allowed(client) || !visible() || !MODEL_TYPES.contains(type)) return null;
        var aim = motion.aim();
        Vec3 position = aim.position();
        BlockPos at = BlockPos.containing(position);
        if (!client.level.hasChunkAt(at)) return null;
        var key = new EntityRenderState();
        key.entityType = type;
        var renderer = client.getEntityRenderDispatcher().getRenderer(key);
        // Mod-supplied renderer classes may require arbitrary inputs outside our
        // narrow receipt-only state factory. Do not invoke those constructors.
        if (renderer == null || !renderer.getClass().getName().startsWith("net.minecraft.client.renderer.entity.")) return null;
        final LivingEntityRenderState state;
        try {
            if (!(renderer.createRenderState() instanceof LivingEntityRenderState living)) return null;
            state = living;
        } catch (RuntimeException unavailable) {
            return null;
        }
        // Never extract from a live or synthetic Entity; only populate renderer state.
        state.entityType = type;
        state.x = position.x; state.y = position.y; state.z = position.z;
        state.distanceToCameraSq = eye.distanceToSqr(position);
        state.ageInTicks = motion.age();
        EntityDimensions dimensions = dimensions();
        state.boundingBoxWidth = dimensions.width();
        state.boundingBoxHeight = dimensions.height();
        state.eyeHeight = dimensions.eyeHeight();
// @since 26.2
        state.lightCoords = LightCoordsUtil.getLightCoords(client.level, at);
// @else
//|        state.lightCoords = net.minecraft.client.renderer.LevelRenderer.getLightCoords(client.level, at);
// @end
        state.pose = pose;
        state.isBaby = baby;
        state.scale = 1f;
        state.ageScale = baby ? .5f : 1f;
        state.bodyRot = aim.yaw();
        state.yRot = Mth.wrapDegrees(aim.headYaw() - aim.yaw());
        state.xRot = aim.pitch();
        state.walkAnimationPos = motion.phase();
        state.walkAnimationSpeed = motion.speed();
        state.hasRedOverlay = motion.hurt();
        if (state instanceof PigRenderState pig) {
            pig.variant = pigVariant != null ? pigVariant : client.level.registryAccess().lookup(Registries.PIG_VARIANT)
                    .flatMap(registry -> registry.get(PigVariants.DEFAULT)).map(Holder::value).orElse(null);
            if (pig.variant == null) return null;
        } else if (state instanceof CowRenderState cow) {
            cow.variant = cowVariant != null ? cowVariant : client.level.registryAccess().lookup(Registries.COW_VARIANT)
                    .flatMap(registry -> registry.get(CowVariants.DEFAULT)).map(Holder::value).orElse(null);
            if (cow.variant == null) return null;
        } else if (state instanceof ChickenRenderState chicken) {
            chicken.variant = chickenVariant != null ? chickenVariant : client.level.registryAccess().lookup(Registries.CHICKEN_VARIANT)
                    .flatMap(registry -> registry.get(ChickenVariants.DEFAULT)).map(Holder::value).orElse(null);
            if (chicken.variant == null) return null;
        } else if (state instanceof SheepRenderState sheep) {
            sheep.woolColor = woolColor; sheep.isSheared = sheared;
        } else if (state instanceof SlimeRenderState slime) {
            slime.size = size;
        } else if (state instanceof CatRenderState cat && catVariant != null) {
            var asset = catVariant.assetInfo(baby);
            if (asset == null || asset.texturePath() == null) return null;
            cat.texture = asset.texturePath();
        } else if (state instanceof WolfRenderState wolf && wolfVariant != null) {
            var asset = baby ? wolfVariant.babyInfo() : wolfVariant.adultInfo();
            if (asset == null || asset.wild() == null || asset.wild().texturePath() == null) return null;
            wolf.texture = asset.wild().texturePath();
        }
        if (state instanceof HumanoidRenderState humanoid) {
            humanoid.isCrouching = pose == Pose.CROUCHING;
            humanoid.isFallFlying = pose == Pose.FALL_FLYING;
            humanoid.isVisuallySwimming = pose == Pose.SWIMMING;
        }
        if (state instanceof ArmedEntityRenderState armed && motion.swing() != null) {
// @since 26.3
            armed.currentSwing = motion.swing();
// @else
//|            armed.attackArm = motion.swing() == net.minecraft.world.InteractionHand.OFF_HAND ? armed.mainArm.getOpposite() : armed.mainArm;
// @end
// @since 26.3
            armed.swingAnimation = motion.swingProgress();
// @else
//|            armed.attackTime = motion.swingProgress();
// @end
        }
        return state;
    }
}

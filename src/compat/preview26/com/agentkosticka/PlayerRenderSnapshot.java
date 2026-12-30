package com.agentkosticka;

import com.agentkosticka.mixin.GhostArmedStateAccess;
import com.agentkosticka.mixin.GhostAvatarStateAccess;
import com.agentkosticka.mixin.GhostLivingStateAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Owns a vanilla avatar extraction, including the baked item states, at the sending tick. */
public final class PlayerRenderSnapshot implements GhostFrame {
    private static volatile int resourceGeneration;
    private final AvatarRenderState value;
    private final ItemStack[] equipment;
    private final int generation;

    private PlayerRenderSnapshot(AvatarRenderState value, LocalPlayer player) {
        this.value = value;
        this.generation = resourceGeneration;
        equipment = new ItemStack[EquipmentSlot.values().length];
        for (EquipmentSlot slot : EquipmentSlot.values()) equipment[slot.ordinal()] = player.getItemBySlot(slot).copy();
        // Vanilla creates fresh item render states on every extraction; own all stacks
        // and never extract into the retained state again.
        value.rightHandItemStack = value.rightHandItemStack.copy();
        value.leftHandItemStack = value.leftHandItemStack.copy();
        value.headEquipment = value.headEquipment.copy();
        value.chestEquipment = value.chestEquipment.copy();
        value.legsEquipment = value.legsEquipment.copy();
        value.feetEquipment = value.feetEquipment.copy();
        value.nameTag = null;
        value.scoreText = null;
        value.leashStates = null;
        value.shadowPieces.clear();
    }

    public static GhostFrame capture(LocalPlayer player) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || !player.isAlive()) return null;
        var renderer = client.getEntityRenderDispatcher().getRenderer(player);
        if (!(renderer instanceof AvatarRenderer<?> avatar)) return null;
        @SuppressWarnings("unchecked")
        AvatarRenderer<LocalPlayer> typed = (AvatarRenderer<LocalPlayer>)(Object)avatar;
        AvatarRenderState state = typed.createRenderState();
        // The movement packet is produced at the end of a game tick. Skip the
        // shadow extraction; the model pose uses this same vanilla extractor.
        typed.extractRenderState(player, state, 1f);
        return new PlayerRenderSnapshot(state, player);
    }

    public static void resourcesReloaded() { resourceGeneration++; }
    @Override public boolean valid() { return generation == resourceGeneration; }
    @Override public long estimatedBytes() { return 16 * 1024; }

    @Override public void apply(RemotePlayer model) {
        model.setPose(value.pose);
        model.setShiftKeyDown(value.isCrouching);
        model.yBodyRot = model.yBodyRotO = value.bodyRot;
        model.yHeadRot = model.yHeadRotO = value.bodyRot + value.yRot;
        for (EquipmentSlot slot : EquipmentSlot.values()) model.setItemSlot(slot, equipment[slot.ordinal()].copy());
    }

    public AvatarRenderState render(EntityRenderState spatial) {
        AvatarRenderState s = new AvatarRenderState();
        AvatarRenderState v = value;
        // Only placement, lighting and camera distance follow the render-time
        // interpolated ghost. All model inputs come from the historical frame.
        s.entityType = v.entityType;
        s.x = spatial.x; s.y = spatial.y; s.z = spatial.z;
        s.distanceToCameraSq = spatial.distanceToCameraSq;
        s.lightCoords = spatial.lightCoords;
        s.ageInTicks = v.ageInTicks;
        s.boundingBoxWidth = v.boundingBoxWidth;
        s.boundingBoxHeight = v.boundingBoxHeight;
        s.eyeHeight = v.eyeHeight;
        s.isInvisible = v.isInvisible;
        s.isDiscrete = v.isDiscrete;
        s.passengerOffset = v.passengerOffset;
        s.bodyRot = v.bodyRot;
        s.yRot = v.yRot;
        s.xRot = v.xRot;
        s.deathTime = v.deathTime;
        s.walkAnimationPos = v.walkAnimationPos;
        s.walkAnimationSpeed = v.walkAnimationSpeed;
        s.scale = v.scale;
        s.ageScale = v.ageScale;
        s.ticksSinceKineticHitFeedback = v.ticksSinceKineticHitFeedback;
        s.isUpsideDown = v.isUpsideDown;
        s.isFullyFrozen = v.isFullyFrozen;
        s.isBaby = v.isBaby;
        s.isInWater = v.isInWater;
        s.isAutoSpinAttack = v.isAutoSpinAttack;
        s.hasRedOverlay = v.hasRedOverlay;
        s.isInvisibleToPlayer = v.isInvisibleToPlayer;
        s.bedOrientation = v.bedOrientation;
        s.pose = v.pose;
        s.wornHeadAnimationPos = v.wornHeadAnimationPos;
        s.wornHeadType = v.wornHeadType;
        s.wornHeadProfile = v.wornHeadProfile;
        s.mainArm = v.mainArm;
        s.rightArmPose = v.rightArmPose;
        s.leftArmPose = v.leftArmPose;
// @since 26.3
        s.currentSwing = v.currentSwing;
// @else
//|        s.attackArm = v.attackArm; s.swingAnimationType = v.swingAnimationType;
// @end
// @since 26.3
        s.swingAnimation = v.swingAnimation;
// @else
//|        s.attackTime = v.attackTime;
// @end
        s.swimAmount = v.swimAmount;
        s.speedValue = v.speedValue;
        s.maxCrossbowChargeDuration = v.maxCrossbowChargeDuration;
        s.ticksUsingItem = v.ticksUsingItem;
        s.useItemHand = v.useItemHand;
        s.isCrouching = v.isCrouching;
        s.isFallFlying = v.isFallFlying;
        s.isVisuallySwimming = v.isVisuallySwimming;
        s.isPassenger = v.isPassenger;
        s.isUsingItem = v.isUsingItem;
        s.elytraRotX = v.elytraRotX;
        s.elytraRotY = v.elytraRotY;
        s.elytraRotZ = v.elytraRotZ;
        s.skin = v.skin;
        s.capeFlap = v.capeFlap;
        s.capeLean = v.capeLean;
        s.capeLean2 = v.capeLean2;
        s.arrowCount = v.arrowCount;
        s.stingerCount = v.stingerCount;
        s.isSpectator = v.isSpectator;
        s.showHat = v.showHat;
        s.showJacket = v.showJacket;
        s.showLeftPants = v.showLeftPants;
        s.showRightPants = v.showRightPants;
        s.showLeftSleeve = v.showLeftSleeve;
        s.showRightSleeve = v.showRightSleeve;
        s.showCape = v.showCape;
        s.fallFlyingTimeInTicks = v.fallFlyingTimeInTicks;
        s.shouldApplyFlyingYRot = v.shouldApplyFlyingYRot;
        s.flyingYRot = v.flyingYRot;
        s.parrotOnLeftShoulder = v.parrotOnLeftShoulder;
        s.parrotOnRightShoulder = v.parrotOnRightShoulder;
        s.id = v.id;
        s.showExtraEars = v.showExtraEars;
        s.rightHandItemStack = v.rightHandItemStack.copy();
        s.leftHandItemStack = v.leftHandItemStack.copy();
        s.headEquipment = v.headEquipment.copy();
        s.chestEquipment = v.chestEquipment.copy();
        s.legsEquipment = v.legsEquipment.copy();
        s.feetEquipment = v.feetEquipment.copy();
        // These detached baked item states are only read by vanilla submission.
        ((GhostArmedStateAccess)s).delayPackets$rightHand(v.rightHandItemState);
        ((GhostArmedStateAccess)s).delayPackets$leftHand(v.leftHandItemState);
        ((GhostLivingStateAccess)s).delayPackets$headItem(v.headItem);
        ((GhostAvatarStateAccess)s).delayPackets$heldOnHead(v.heldOnHead);
        return s;
    }
}

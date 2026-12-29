package com.agentkosticka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;

import java.util.ArrayList;
import java.util.List;

/** Only exceptions and optional loss filters need names. New gameplay packets queue by default. */
final class PacketRules {
    private PacketRules() {}

    static boolean immediate(Packet<?> packet) {
        return packet instanceof ClientboundKeepAlivePacket || packet instanceof ServerboundKeepAlivePacket;
    }

    static boolean boundary(Packet<?> packet) {
        return packet instanceof ClientboundLoginPacket || packet instanceof ClientboundRespawnPacket;
    }

    static boolean disconnect(Packet<?> packet) {
        return packet instanceof ClientboundDisconnectPacket;
    }

    static boolean block(Packet<?> packet) {
        return packet instanceof ClientboundBlockUpdatePacket
                || packet instanceof ClientboundBlockEntityDataPacket
                || packet instanceof ClientboundBlockEventPacket
                || packet instanceof ClientboundBlockDestructionPacket
                || packet instanceof ClientboundSectionBlocksUpdatePacket
                || packet instanceof ClientboundLevelChunkWithLightPacket
                || packet instanceof ClientboundLightUpdatePacket
                || packet instanceof ClientboundChunksBiomesPacket
                || packet instanceof ClientboundForgetLevelChunkPacket
                || packet instanceof ClientboundLevelEventPacket
                || packet instanceof ClientboundSetChunkCacheRadiusPacket
                || packet instanceof ClientboundSetChunkCacheCenterPacket;
    }

    static boolean entity(Packet<?> packet) {
        return packet instanceof ClientboundAddEntityPacket
                || packet instanceof ClientboundAddPlayerPacket
                || packet instanceof ClientboundAddExperienceOrbPacket
                || packet instanceof ClientboundRemoveEntitiesPacket
                || packet instanceof ClientboundSetEntityMotionPacket
                || packet instanceof ClientboundSetEntityDataPacket
                || packet instanceof ClientboundTeleportEntityPacket
                || packet instanceof ClientboundMoveEntityPacket
                || packet instanceof ClientboundRotateHeadPacket
                || packet instanceof ClientboundAnimatePacket
                || packet instanceof ClientboundSetPassengersPacket
                || packet instanceof ClientboundSetEntityLinkPacket
                || packet instanceof ClientboundEntityEventPacket
                || packet instanceof ClientboundDamageEventPacket
                || packet instanceof ClientboundHurtAnimationPacket
                || packet instanceof ClientboundSetEquipmentPacket
                || packet instanceof ClientboundUpdateMobEffectPacket
                || packet instanceof ClientboundRemoveMobEffectPacket
                || packet instanceof ClientboundSoundEntityPacket
                || packet instanceof ClientboundUpdateAttributesPacket;
    }

    // Decide loss at arrival, before buffering. Never re-filter a packet during replay.
    static Packet<?> filter(Packet<?> packet, Controls controls) {
        if (!controls.blocks() && !controls.entities()) return packet;
        if (packet instanceof ClientboundBundlePacket bundle) {
            List<Packet<ClientGamePacketListener>> kept = new ArrayList<>();
            for (var child : bundle.subPackets()) {
                if (!discard(child, controls)) kept.add(child);
            }
            return kept.isEmpty() ? null : new ClientboundBundlePacket(kept);
        }
        return discard(packet, controls) ? null : packet;
    }

    private static boolean discard(Packet<?> packet, Controls controls) {
        return (controls.blocks() && block(packet)) || (controls.entities() && entity(packet));
    }
}

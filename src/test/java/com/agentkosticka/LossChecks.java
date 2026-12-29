package com.agentkosticka;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.objenesis.ObjenesisStd;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The test classpath uses official names, even on versions remapped for distribution. */
final class LossChecks {
    private enum Loss { BLOCK, ENTITY, NEITHER }

    private static Loss expected(Class<?> type) {
        Class<?> outer = type.getEnclosingClass();
        return switch ((outer == null ? type : outer).getSimpleName()) {
            case "ClientboundBlockUpdatePacket", "ClientboundBlockEntityDataPacket",
                    "ClientboundBlockEventPacket", "ClientboundBlockDestructionPacket",
                    "ClientboundSectionBlocksUpdatePacket", "ClientboundLevelChunkWithLightPacket",
                    "ClientboundLightUpdatePacket", "ClientboundChunksBiomesPacket",
                    "ClientboundForgetLevelChunkPacket", "ClientboundLevelEventPacket",
                    "ClientboundSetChunkCacheRadiusPacket", "ClientboundSetChunkCacheCenterPacket",
                    "ClientboundAddTransientBlockPacket" -> Loss.BLOCK;
            case "ClientboundAddEntityPacket", "ClientboundAddPlayerPacket",
                    "ClientboundAddExperienceOrbPacket", "ClientboundRemoveEntitiesPacket",
                    "ClientboundSetEntityMotionPacket", "ClientboundSetEntityDataPacket",
                    "ClientboundTeleportEntityPacket", "ClientboundMoveEntityPacket",
                    "ClientboundRotateHeadPacket", "ClientboundAnimatePacket",
                    "ClientboundSetPassengersPacket", "ClientboundSetEntityLinkPacket",
                    "ClientboundEntityEventPacket", "ClientboundDamageEventPacket",
                    "ClientboundHurtAnimationPacket", "ClientboundSetEquipmentPacket",
                    "ClientboundUpdateMobEffectPacket", "ClientboundRemoveMobEffectPacket",
                    "ClientboundSoundEntityPacket", "ClientboundUpdateAttributesPacket",
                    "ClientboundEntityPositionSyncPacket", "ClientboundMoveMinecartPacket",
                    "ClientboundSwingAnimationPacket", "ClientboundAddEntityMotionPacket" -> Loss.ENTITY;
            default -> Loss.NEITHER;
        };
    }

    static void check(Packet<?> packet, ObjenesisStd factory) {
        String name = packet.getClass().getName();
        Loss rule = expected(packet.getClass());
        for (int mask = 1; mask <= 3; mask++) {
            boolean blocks = (mask & 1) != 0;
            boolean entities = (mask & 2) != 0;
            boolean discard = (blocks && rule == Loss.BLOCK) || (entities && rule == Loss.ENTITY);
            var handler = new DelayHandler(() -> true, System::nanoTime);
            var channel = new EmbeddedChannel(handler);
            handler.configure(new Controls(false, true, blocks, entities, false), null);
            // Bundles need a real iterable. Use a packet that should always survive either filter.
            var time = factory.newInstance(ClientboundSetTimePacket.class);
            Object input = packet instanceof ClientboundBundlePacket
                    ? new ClientboundBundlePacket(List.of(time)) : packet;
            assertFalse(channel.writeInbound(input), name);
            handler.configure(Controls.OFF, null);
            Object result = channel.readInbound();
            if (discard) assertNull(result, name);
            else if (input instanceof ClientboundBundlePacket) {
                var bundle = assertInstanceOf(ClientboundBundlePacket.class, result, name);
                assertIterableEquals(List.of(time), bundle.subPackets());
            } else assertSame(input, result, name);
            assertFalse(channel.finishAndReleaseAll(), name);
        }
        System.out.println("FILTER " + name + " " + rule);
    }
}

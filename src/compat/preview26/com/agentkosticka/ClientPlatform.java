package com.agentkosticka;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import net.minecraft.network.protocol.Packet;

final class ClientPlatform {
    static void registerPreview() { PendingBlocks.register(); GhostFrames.register(PlayerRenderSnapshot::capture); }

    static long retainedBytes(Packet<?> packet) {
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket chunk
                && chunk.chunkData() != null && chunk.lightData() != null) {
            var bytes = chunk.chunkData().getReadBuffer();
            try {
                return 16_384L + bytes.readableBytes() * 2L + lightBytes(chunk.lightData());
            } finally { bytes.release(); }
        }
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundLightUpdatePacket light
                && light.lightData() != null) return lightBytes(light.lightData());
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket biomes
                && biomes.chunkBiomeData() != null) {
            long size = 1024L;
            for (var entry : biomes.chunkBiomeData()) size += 64L + entry.buffer().length;
            return size;
        }
        return -1;
    }

    private static long lightBytes(net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData light) {
        return 4096L + light.skyUpdates().stream().mapToLong(a -> a.length).sum()
                + light.blockUpdates().stream().mapToLong(a -> a.length).sum();
    }

    static KeyMapping register(KeyMapping key) {
        return KeyMappingHelper.registerKeyMapping(key);
    }

    static void message(LocalPlayer player, Component text) {
        player.sendSystemMessage(text);
    }
}

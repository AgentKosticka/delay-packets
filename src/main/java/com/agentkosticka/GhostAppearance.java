package com.agentkosticka;

public final class GhostAppearance {
    private GhostAppearance() {}

    static int percent(int value) { return Math.max(0, Math.min(100, value)); }
    static int alpha(int percent) { return (percent(percent) * 255 + 50) / 100; }

    public static int playerAlpha() {
        var settings = PacketDelayClient.SETTINGS;
        return settings.showClone ? alpha(settings.playerGhostOpacity) : 0;
    }

    public static boolean playerEnabled(net.minecraft.client.Minecraft client) {
        var server = client.getSingleplayerServer();
        return server != null && !server.isPublished() && client.player != null && client.level != null
                && playerAlpha() > 0;
    }

    public enum ServerCategory {
        ENTITIES("entities", "serverEntitiesOpacity"), ITEMS("items", "serverItemsOpacity"),
        EXPERIENCE("experience", "serverExperienceOpacity"), BLOCK_GEOMETRY("block_geometry", "serverBlockGeometryOpacity"),
        BLOCK_OUTLINES("block_outlines", "serverBlockOutlinesOpacity");
        final String label, opacityKey;
        ServerCategory(String label, String opacityKey) { this.label = label; this.opacityKey = opacityKey; }
    }

    static int serverAlpha(Settings settings, ServerCategory category) {
        return settings.showPending && settings.shown(category) ? alpha(settings.opacity(category)) : 0;
    }
    public static int serverAlpha(ServerCategory category) {
        return serverAlpha(PacketDelayClient.SETTINGS, category);
    }
    public static int serverAlpha() {
        int highest = 0;
        for (var category : ServerCategory.values()) highest = Math.max(highest, serverAlpha(category));
        return highest;
    }

    public static int tint(int rgb, int alpha) { return (alpha << 24) | (rgb & 0x00ffffff); }
}

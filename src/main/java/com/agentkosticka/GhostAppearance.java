package com.agentkosticka;

public final class GhostAppearance {
    private GhostAppearance() {}

    static int percent(int value) { return Math.max(0, Math.min(100, value)); }
    static int alpha(int percent) { return (percent(percent) * 255 + 50) / 100; }

    public static int playerAlpha() {
        var settings = PacketDelayClient.SETTINGS;
        return settings.showClone ? alpha(settings.playerGhostOpacity) : 0;
    }

    public static int serverAlpha() {
        var settings = PacketDelayClient.SETTINGS;
        return settings.showPending ? alpha(settings.serverGhostOpacity) : 0;
    }

    public static int tint(int rgb, int alpha) { return (alpha << 24) | (rgb & 0x00ffffff); }
}

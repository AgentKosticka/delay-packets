package com.agentkosticka;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.Arrays;
import java.util.List;

public final class ClientTest implements ClientModInitializer {
    private static Entity drawn;
    private int tick;
    private boolean started;
    private double origin;
    private volatile double serverZ = Double.NaN;

    public static void rendered(Entity entity) {
        if (entity instanceof RemotePlayer) drawn = entity;
    }

    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::run);
    }

    private static KeyMapping key(Minecraft client, String action) {
        return Arrays.stream(client.options.keyMappings)
                .filter(key -> key.getName().equals("key.delaypackets.keybinding." + action))
                .findFirst().orElseThrow();
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Entity ghost() {
        var items = Ghost.render(List.of()).iterator();
        Entity model = items.hasNext() ? items.next() : null;
        check(!items.hasNext(), "duplicate ghost");
        return model;
    }

    private void run(Minecraft client) {
        if (!started && client.screen instanceof TitleScreen && client.getOverlay() == null) {
            started = true;
            if (FabricLoader.getInstance().isModLoaded("modmenu")
                    && FabricLoader.getInstance().isModLoaded("cloth-config")) {
                var parent = client.screen;
                var screen = new Menu().getModConfigScreenFactory().create(parent);
                check(screen != null, "config screen missing");
                client.setScreen(screen);
                client.setScreen(parent);
                System.out.println("DELAY MENU PASS");
            }
            String name = "test-" + System.currentTimeMillis();
            client.createWorldOpenFlows().createFreshLevel(name,
                    new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                            new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(42L, false, false), access -> access.registryOrThrow(Registries.WORLD_PRESET)
                            .getOrThrow(WorldPresets.FLAT).createWorldDimensions());
        }
        if (client.player == null || client.level == null || client.screen != null) return;
        var player = client.player;
        var server = client.getSingleplayerServer();
        var id = player.getUUID();
        switch (++tick) {
            case 25 -> {
                check(ghost() == null, "unexpected ghost before activation");
                origin = player.getZ();
                player.setYRot(-720);
                player.setXRot(10);
                key(client, "hold.outgoing").setDown(true);
                key(client, "hold.incoming").setDown(true);
                client.getEntityRenderDispatcher().setRenderHitBoxes(true);
            }
            case 29 -> {
                Entity model = ghost();
                check(model != null && model.getZ() == origin, "missing or displaced ghost");
                check(client.level.getEntity(model.getId()) == null, "ghost registered in level");
                check(client.level.getPlayerByUUID(id) == player, "local UUID replaced");
                check(player.getYRot() == -720, "ghost changed real yaw");
                player.setPos(player.getX(), player.getY(), origin - 3);
                server.execute(() -> server.getPlayerList().getPlayer(id).connection.send(
                        new ClientboundSetExperiencePacket(0.5F, 42, 17)));
            }
            case 36 -> server.execute(() -> serverZ = server.getPlayerList().getPlayer(id).getZ());
            case 44 -> {
                check(player.experienceLevel != 17, "incoming was not held");
                check(Math.abs(serverZ - origin) < 0.01, "outgoing was not held: " + serverZ);
                check(ghost() != null && ghost().getZ() == origin, "held ghost moved");
                check(drawn == ghost(), "ghost never rendered");
                check(client.crosshairPickEntity != ghost(), "targetable ghost");
                key(client, "hold.incoming").setDown(false);
            }
            case 50 -> {
                check(player.experienceLevel == 17, "incoming replay failed");
                check(ghost() != null, "incoming release removed outgoing ghost");
                key(client, "hold.outgoing").setDown(false);
            }
            case 56 -> server.execute(() -> serverZ = server.getPlayerList().getPlayer(id).getZ());
            case 63 -> {
                check(Math.abs(serverZ - origin + 3) < 0.01, "movement not released");
                check(ghost() == null, "ghost survived release");
                key(client, "delay.outgoing").setDown(true);
            }
            case 67 -> {
                check(ghost() != null, "timed ghost absent");
                player.setPos(player.getX(), player.getY(), origin - 5);
            }
            case 100 -> {
                check(Math.abs(ghost().getZ() - origin + 5) < 0.01, "timed ghost failed to follow");
                PacketDelayClient.SETTINGS.showClone = false;
            }
            case 103 -> {
                check(ghost() == null, "hidden ghost still present");
                key(client, "delay.outgoing").setDown(false);
                key(client, "hold.outgoing").setDown(true);
            }
            case 107 -> {
                check(ghost() == null, "ghost enabled against config");
                key(client, "hold.outgoing").setDown(false);
            }
            case 112 -> {
                System.out.println("DELAY CLIENT PASS: inbound, outbound, timed, render, hitboxes, hidden, release");
                client.stop();
            }
        }
    }
}

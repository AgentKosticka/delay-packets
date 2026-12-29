package com.agentkosticka;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;

import java.util.Arrays;

/** Disposable local game: a known pig and a genuinely received held spawn both die. */
public final class DeathSequenceRegression implements ClientModInitializer {
    private static DeathSequenceRegression active;
    private static final class Sample {
        int visible, dying;
        float firstDeath = -1, maxDeath;
        void accept(LivingEntityRenderState state) {
            visible++;
            if (state.deathTime > 0) {
                if (dying++ == 0) firstDeath = state.deathTime;
                maxDeath = Math.max(maxDeath, state.deathTime);
            }
        }
        boolean animated() { return dying > 1 && maxDeath > firstDeath + .3f; }
    }

    private final Sample known = new Sample(), spawned = new Sample();
    private volatile int knownId, spawnedId;
    private volatile double knownX, spawnedX, focusZ;
    private int tick, knownAfterRemoval, spawnedAfterRemoval;
    private boolean started;

    @Override public void onInitializeClient() {
        active = this;
        ClientTickEvents.END_CLIENT_TICK.register(this::run);
    }

    static void submitted(EntityRenderState state) {
        var test = active;
        if (test == null || !GhostRenderState.isGhost(state) || state.entityType != EntityTypes.PIG
                || !(state instanceof LivingEntityRenderState living) || Math.abs(state.z - test.focusZ) > 1) return;
        if (Math.abs(state.x - test.knownX) < .7) test.known.accept(living);
        else if (Math.abs(state.x - test.spawnedX) < .7) test.spawned.accept(living);
    }

    private static void hold(Minecraft mc, boolean on) {
        Arrays.stream(mc.options.keyMappings).filter(k -> k.getName().equals("key.delaypackets.keybinding.hold.incoming"))
                .findFirst().orElseThrow().setDown(on);
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private void run(Minecraft mc) {
        if (!started && ClientTestScreens.current(mc) instanceof TitleScreen && ClientTestScreens.ready(mc)) {
            started = true; ClientTestWorld.open(mc); return;
        }
        if (mc.level == null || mc.player == null || ClientTestScreens.current(mc) != null) return;
        var server = mc.getSingleplayerServer();
        var pid = mc.player.getUUID();
        mc.player.setYRot(0); mc.player.setXRot(0);
        switch (++tick) {
            case 15 -> server.execute(() -> {
                var player = server.getPlayerList().getPlayer(pid);
                var level = player.level();
                var pig = EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND);
                pig.setNoAi(true); pig.setPersistenceRequired();
                knownX = player.getX() - 1.4; spawnedX = player.getX() + 1.4; focusZ = player.getZ() + 5.5;
                pig.setPos(knownX, player.getY(), focusZ);
                level.addFreshEntity(pig); knownId = pig.getId();
            });
            case 30 -> {
                check(mc.level.getEntity(knownId) instanceof LivingEntity, "known pig did not arrive");
                hold(mc, true);
            }
            case 35 -> server.execute(() -> {
                var player = server.getPlayerList().getPlayer(pid);
                var pig = EntityTypes.PIG.create(player.level(), EntitySpawnReason.COMMAND);
                pig.setNoAi(true); pig.setPersistenceRequired();
                pig.setPos(spawnedX, player.getY(), focusZ);
                player.level().addFreshEntity(pig); spawnedId = pig.getId();
            });
            case 50 -> {
                check(spawnedId != 0 && mc.level.getEntity(spawnedId) == null, "held spawn entered client world");
                check(spawned.visible > 0, "queued newly-spawned pig never rendered");
                server.execute(() -> {
                    var level = server.getPlayerList().getPlayer(pid).level();
                    ((LivingEntity)level.getEntity(knownId)).kill(level);
                    ((LivingEntity)level.getEntity(spawnedId)).kill(level);
                });
            }
            case 83 -> {
                check(((LivingEntity)mc.level.getEntity(knownId)).getHealth() > 0, "death changed delayed client entity before release");
                check(mc.level.getEntity(spawnedId) == null, "held spawn entered world during death");
                System.out.println("DEATH SAMPLES known=" + known.dying + " " + known.firstDeath + ".." + known.maxDeath
                        + "; held-spawn=" + spawned.dying + " " + spawned.firstDeath + ".." + spawned.maxDeath);
                check(known.animated(), "known stationary pig did not show an independent death animation");
                check(spawned.animated(), "newly spawned held pig did not show an independent death animation");
                knownAfterRemoval=known.visible; spawnedAfterRemoval=spawned.visible;
            }
            case 90 -> {
                check(knownAfterRemoval == known.visible && spawnedAfterRemoval == spawned.visible,
                        "ghost persisted after received remove packet");
                hold(mc, false);
            }
            case 103 -> {
                check(mc.level.getEntity(knownId) == null && mc.level.getEntity(spawnedId) == null, "release did not remove both dead pigs");
                check(PendingView.packets(mc).isEmpty(), "death queue remained after release");
                active = null;
                System.out.println("DEATH SEQUENCE PASS: known stationary and pending-spawn pig showed received progress and cleared on remove/release");
                mc.stop();
            }
        }
    }
}

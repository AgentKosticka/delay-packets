package com.agentkosticka;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Real submitEvents, not an artificial frustum: compare a separated live and queued pig, then the outgoing avatar. */
public final class FrustumRegression implements ClientModInitializer {
    enum Phase { OFF, IN_VISIBLE, IN_HIDDEN, OUT_VISIBLE, OUT_HIDDEN }
    private static volatile Phase phase = Phase.OFF;
    private static volatile Vec3 actual, target, avatar;
    private static int qualified, failed;
    private static String lastFailure;
    private static final ThreadLocal<Frame> frame = new ThreadLocal<>();
    private boolean started;
    private volatile int pigId;
    private int tick;

    private static final class Frame {
        final Phase phase;
        int real, ghost, extractedReal, extractedGhost;
        Frame(Phase phase) { this.phase = phase; }
    }

    private static AABB box(Vec3 at, boolean player) {
        double half = player ? .3 : .45;
        return new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + (player ? 1.8 : .9), at.z + half);
    }
    private static boolean near(EntityRenderState e, Vec3 point) {
        return point != null && point.distanceToSqr(e.x, e.y, e.z) < .75 * .75;
    }
    private static boolean incoming(Phase p) { return p == Phase.IN_VISIBLE || p == Phase.IN_HIDDEN; }
    private static boolean visible(Phase p) { return p == Phase.IN_VISIBLE || p == Phase.OUT_VISIBLE; }

    public static void beginFrame(LevelRenderState level) {
        frame.remove();
        Phase p = phase;
        if (p == Phase.OFF || level.cameraRenderState == null || level.cameraRenderState.cullFrustum == null) return;
        var frustum = level.cameraRenderState.cullFrustum;
        if (incoming(p)) {
            if (actual == null || target == null || frustum.isVisible(box(actual, false)) == visible(p)
                    || frustum.isVisible(box(target, false)) != visible(p)) return;
        } else if (avatar == null || frustum.isVisible(box(avatar, true)) != visible(p)) return;
        Frame f = new Frame(p);
        for (var e : level.entityRenderStates) count(f, e, true);
        frame.set(f);
    }
    public static void submitted(EntityRenderState state) {
        Frame f = frame.get();
        if (f != null) count(f, state, false);
    }
    private static void count(Frame f, EntityRenderState e, boolean extract) {
        boolean ghost = GhostRenderState.isGhost(e);
        if (incoming(f.phase)) {
            if (e.entityType != EntityTypes.PIG) return;
            if (ghost && near(e, target)) {
                if (extract) f.extractedGhost++; else f.ghost++;
            } else if (!ghost && near(e, actual)) {
                if (extract) f.extractedReal++; else f.real++;
            }
        } else if (ghost && e.entityType == EntityTypes.PLAYER && near(e, avatar)) {
            if (extract) f.extractedGhost++; else f.ghost++;
        }
    }
    public static synchronized void endFrame() {
        Frame f = frame.get(); frame.remove();
        if (f == null || f.phase != phase) return;
        ++qualified;
        int expectedGhost = visible(f.phase) ? 1 : 0;
        int expectedReal = incoming(f.phase) && !visible(f.phase) ? 1 : 0;
        if (f.ghost != expectedGhost || f.extractedGhost != expectedGhost || f.real != expectedReal || f.extractedReal != expectedReal) {
            ++failed;
            lastFailure = f.phase + " real=" + f.real + "/" + f.extractedReal + " ghost=" + f.ghost + "/" + f.extractedGhost
                    + " expected real=" + expectedReal + " ghost=" + expectedGhost;
        }
    }
    private static synchronized void watch(Phase p) { qualified = failed = 0; lastFailure = null; phase = p; }
    private static synchronized void report(Phase p) {
        check(phase == p && qualified >= 3, "did not observe genuine opposing frusta for " + p + " frames=" + qualified);
        check(failed == 0, "wrong or duplicate extracted/submitted ghost in " + failed + "/" + qualified + " frames: " + lastFailure);
        System.out.println("FRUSTUM " + p + " PASS: " + qualified + " frames, exact independent culling and no duplicates");
        phase = Phase.OFF;
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void key(Minecraft client, String name, boolean down) {
        java.util.Arrays.stream(client.options.keyMappings).filter(k -> k.getName().equals("key.delaypackets.keybinding." + name))
                .findFirst().orElseThrow().setDown(down);
    }
    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::run); }
    private void run(Minecraft mc) {
        try {
            if (!started && ClientTestScreens.current(mc) instanceof TitleScreen && ClientTestScreens.ready(mc)) {
                started = true;
                PacketDelayClient.SETTINGS.showPending = true;
                PacketDelayClient.SETTINGS.showClone = true;
                ClientTestWorld.open(mc);
                return;
            }
            if (mc.level == null || mc.player == null || ClientTestScreens.current(mc) != null) return;
            var player = mc.player; var server = mc.getSingleplayerServer(); var pid = player.getUUID();
            switch (++tick) {
                case 25 -> {
                    actual = player.position().add(7, 0, 0);
                    target = player.position().add(-7, 0, 0);
                    player.setYRot(90); player.setXRot(0);
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(pid);
                        var pig = EntityTypes.PIG.create(sp.level(), EntitySpawnReason.COMMAND);
                        pig.setNoAi(true); pig.setPos(actual.x,actual.y,actual.z);
                        sp.level().addFreshEntity(pig); pigId = pig.getId();
                    });
                }
                case 40 -> {
                    var pig = mc.level.getEntity(pigId);
                    check(pig != null && pig.position().distanceToSqr(actual) < 1, "live pig not synchronized before incoming hold");
                    actual = pig.position(); target = new Vec3(target.x, actual.y, target.z);
                    key(mc, "hold.incoming", true);
                }
                case 45 -> server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(pid);
                    var pig = sp.level().getEntity(pigId);
                    pig.setPos(target.x,target.y,target.z);
                    sp.connection.send(ClientboundTeleportEntityPacket.teleport(pigId,
                            new PositionMoveRotation(target, Vec3.ZERO, pig.getYRot(),pig.getXRot()), java.util.Set.of(), true));
                });
                case 60 -> {
                    check(mc.level.getEntity(pigId).position().distanceToSqr(actual) < .1, "incoming teleport changed live pig before release");
                    watch(Phase.IN_VISIBLE);
                }
                case 80 -> {
                    report(Phase.IN_VISIBLE);
                    player.setYRot(-90); player.setXRot(0);
                }
                case 85 -> watch(Phase.IN_HIDDEN);
                case 105 -> {
                    report(Phase.IN_HIDDEN);
                    key(mc,"hold.incoming",false);
                }
                case 120 -> {
                    player.setYRot(90); player.setXRot(0);
                    avatar = player.position();
                    key(mc, "hold.outgoing", true);
                }
                case 125 -> player.setPos(avatar.x+7,avatar.y,avatar.z);
                case 140 -> watch(Phase.OUT_VISIBLE);
                case 160 -> {
                    report(Phase.OUT_VISIBLE);
                    player.setYRot(-90); player.setXRot(0);
                }
                case 165 -> watch(Phase.OUT_HIDDEN);
                case 185 -> {
                    report(Phase.OUT_HIDDEN);
                    key(mc, "hold.outgoing", false);
                    System.out.println("FRUSTUM REGRESSION PASS: known pig and outgoing avatar independently visible and culled");
                    mc.stop();
                }
            }
        } catch(Throwable ex) {
            ex.printStackTrace(); System.out.println("FRUSTUM REGRESSION FAIL: " + ex);
            mc.stop();
        }
    }
}

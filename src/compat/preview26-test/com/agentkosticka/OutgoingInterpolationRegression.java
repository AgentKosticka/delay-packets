package com.agentkosticka;

import com.agentkosticka.mixin.ConnectionAccess;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Real render submission samples must fall inside individual visual tick segments, not only between packet endpoints. */
public final class OutgoingInterpolationRegression implements ClientModInitializer {
    private record Segment(double from, double to, double first, double released, double source) {}
    private record Observation(Segment segment, float partial, double modelFrom, double modelTo, double extracted) {}
    private static final java.util.Map<EntityRenderState,Observation> samples = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static volatile Segment segment;
    private static volatile int hiddenLagFrames, movingFrames, interiorFrames, overshoots, qualifiedPartials, mismatches, unmatched;
    private static volatile int examples;
    private boolean started;
    private int tick;
    private Vec3 origin;
    private static volatile double originX = Double.NaN;
    private volatile double serverX = Double.NaN;

    /** Direct update hook; not dependent on Fabric listener ordering or renderer buffering. */
    public static void motionTick(Minecraft mc, Vec3 before, Vec3 after) {
        if (!Double.isFinite(originX) || after == null || mc.player == null || mc.getConnection() == null) {
            segment = null; return;
        }
        var handler = handler(mc);
        var sent = handler == null ? null : handler.position();
        if (sent == null) { segment = null; return; }
        segment = new Segment(before == null ? after.x : before.x, after.x, originX, sent.x(), mc.player.getX());
    }
    public static void extracted(Entity entity, float partial, EntityRenderState state) {
        Segment s = segment;
        if (s == null || !Ghost.isGhost(entity) || !(state instanceof AvatarRenderState) || !GhostRenderState.isGhost(state)) return;
        samples.put(state, new Observation(s, partial, entity.oldPosition().x, entity.getX(), state.x));
    }
    public static void submitted(EntityRenderState e) {
        Observation o = samples.remove(e);
        if (o == null) return;
        Segment s = o.segment;
        double x = e.x;
        if (x < s.first - .02 || x > s.released + .02) overshoots++;
        if (s.source > s.first + 3 && Math.abs(s.released - s.first) < .02 && Math.abs(x - s.first) < .02) hiddenLagFrames++;
        double low = Math.min(s.from, s.to), high = Math.max(s.from, s.to);
        if (high - low > .02) {
            movingFrames++;
            if (Math.abs(s.to-o.modelTo) > .005) unmatched++;
            else {
                double expected = s.from + o.partial*(s.to-s.from);
                if (expected > low+.005 && expected < high-.005) qualifiedPartials++;
                if (Math.abs(x-expected) > .005 || Math.abs(o.extracted-x) > .005) mismatches++;
                if (x > low + .005 && x < high - .005) interiorFrames++;
                if (examples++ < 15) System.out.printf(java.util.Locale.ROOT,
                        "OUTGOING SAMPLE partial=%.3f tick=%.3f..%.3f model=%.3f..%.3f extracted=%.3f submitted=%.3f expected=%.3f%n",
                        o.partial, s.from,s.to,o.modelFrom,o.modelTo,o.extracted,x,expected);
            }
        }
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static DelayHandler handler(Minecraft mc) {
        return ((ConnectionAccess)mc.getConnection().getConnection()).delayPackets$channel().pipeline().get(DelayHandler.class);
    }
    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::run); }
    private void run(Minecraft mc) {
        try {
            if (!started && ClientTestScreens.current(mc) instanceof TitleScreen && ClientTestScreens.ready(mc)) {
                started = true;
                PacketDelayClient.SETTINGS.showClone = true;
                PacketDelayClient.SETTINGS.networkEnabled = true;
                ClientTestWorld.open(mc);
                return;
            }
            if (mc.level == null || mc.player == null || ClientTestScreens.current(mc) != null) return;
            var player = mc.player;
            switch (++tick) {
                case 25 -> { player.setYRot(90); player.setXRot(0); }
                case 30 -> PacketDelayClient.SETTINGS.outgoingDelayMs = 1200;
                case 35 -> {
                    origin = player.position(); originX = origin.x;
                    check(Math.abs(handler(mc).position().x()-origin.x) < .02, "initial player ghost position is not current");
                    player.setPos(origin.x+6, origin.y, origin.z);
                }
                case 41 -> player.setPos(origin.x+12, origin.y, origin.z);
                case 100 -> {
                    var server = mc.getSingleplayerServer(); var pid = player.getUUID();
                    server.execute(() -> serverX = server.getPlayerList().getPlayer(pid).getX());
                }
                case 110 -> {
                    check(Math.abs(handler(mc).position().x() - (origin.x+12)) < .02, "outgoing movement did not release");
                    check(Math.abs(serverX-(origin.x+12)) < .02, "server did not reach actual sent position: " + serverX);
                    check(Math.abs(player.getX()-(origin.x+12)) < .02, "ghost drawing changed the local player");
                    check(hiddenLagFrames >= 3, "no frozen avatar observed before release: " + hiddenLagFrames);
                    check(movingFrames >= 5, "not enough moving render observations: " + movingFrames);
                    check(qualifiedPartials >= 3, "insufficient interior partial ticks=" + qualifiedPartials + " moving=" + movingFrames + " unmatched=" + unmatched);
                    check(interiorFrames >= 3 && mismatches == 0 && unmatched == 0, "ghost jumped or mismatched visual tick endpoints: " + interiorFrames + "/" + movingFrames
                            + " frames interpolated, qualified=" + qualifiedPartials + " mismatches=" + mismatches + " unmatched=" + unmatched);
                    check(overshoots == 0, "visual avatar extrapolated beyond successfully released displacement: " + overshoots);
                    originX = Double.NaN; segment = null;
                    System.out.println("OUTGOING INTERPOLATION PASS: custom 1200ms delay, " + hiddenLagFrames + " pre-release frozen frames, "
                            + interiorFrames + "/" + movingFrames + " within-tick submitted positions, " + qualifiedPartials + " qualified partial ticks, no extrapolation");
                    mc.stop();
                    return;
                }
            }

        } catch(Throwable ex) {
            ex.printStackTrace(); System.out.println("OUTGOING INTERPOLATION FAIL: " + ex);
            mc.stop();
        }
    }
}

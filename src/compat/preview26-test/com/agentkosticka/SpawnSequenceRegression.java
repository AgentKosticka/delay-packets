package com.agentkosticka;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

/** Verify real integrated-server spawn/relative-motion/removal, without altering client world. */
public final class SpawnSequenceRegression implements ClientModInitializer {
    private static SpawnSequenceRegression active;
    private volatile int firstId, secondId;
    private volatile Vec3 start, moved;
    private int tick, titleTicks, seenStart, seenMoved;
    private boolean started, quitting;
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    static synchronized void submitted(EntityRenderState state) {
        var test = active;
        if (test == null || test.start == null || !GhostRenderState.isGhost(state) || state.entityType != EntityTypes.PIG
                || !(state instanceof LivingEntityRenderState living)) return;
        if (new Vec3(living.x,living.y,living.z).distanceToSqr(test.start) < 0.3) test.seenStart++;
        if (test.moved != null && new Vec3(living.x,living.y,living.z).distanceToSqr(test.moved) < 0.3) test.seenMoved++;
    }
    private static void hold(Minecraft mc, boolean enabled) {
        Arrays.stream(mc.options.keyMappings).filter(k -> k.getName().equals("key.delaypackets.keybinding.hold.incoming"))
                .findFirst().orElseThrow().setDown(enabled);
    }
    public void onInitializeClient() { active=this; ClientTickEvents.END_CLIENT_TICK.register(this::run); }

    private void run(Minecraft mc) {
        try {
            if(quitting) {
                if(mc.level == null && ++titleTicks == 8) {
                    int checked=0;
                    for(var f:mc.levelExtractor.getClass().getDeclaredFields()) {
                        if (!(f.getName().endsWith("delayPackets$spawns") || f.getName().endsWith("delayPackets$spawnMotions"))) continue;
                        f.setAccessible(true); checked++;
                        check(((java.util.Map<?,?>)f.get(mc.levelExtractor)).isEmpty(), "retained spawned preview on title");
                    }
                    check(checked == 2, "missing teardown checks");
                    active=null;
                    System.out.println("SPAWN SEQUENCE PASS: queued spawn, movement, visibility, remove, frustum, release and disconnect");
                    mc.stop();
                }
                return;
            }
            if (!started && ClientTestScreens.current(mc) instanceof TitleScreen && ClientTestScreens.ready(mc)) {
                started=true; ClientTestWorld.open(mc); return;
            }
            if(mc.level==null || mc.player==null || ClientTestScreens.current(mc)!=null) return;
            var server=mc.getSingleplayerServer(); var pid=mc.player.getUUID();
            if(tick<70 || tick>=90) { mc.player.setYRot(0); mc.player.setXRot(0); }
            switch(++tick) {
                case 25 -> hold(mc,true);
                case 30 -> server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(pid);
                    start=sp.position().add(0,0,5); moved=start.add(2,0,1);
                    var pig=EntityTypes.PIG.create(sp.level(),EntitySpawnReason.COMMAND);
                    pig.setNoAi(true); pig.setPersistenceRequired(); pig.setPos(start.x,start.y,start.z);
                    sp.level().addFreshEntity(pig); firstId=pig.getId();
                });
                case 55 -> {
                    check(firstId!=0 && mc.level.getEntity(firstId)==null,"queued spawn entered live world");
                    check(seenStart>=2,"received spawn did not draw ordinary pig model");
                    server.execute(()->{var sp=server.getPlayerList().getPlayer(pid);var pig=sp.level().getEntity(firstId);
                        pig.setPos(moved.x,moved.y,moved.z); });
                }
                case 70 -> {
                    check(seenMoved>=2,"queued spawn movement not drawn");
                    check(mc.level.getEntity(firstId)==null,"queued movement installed entity");
                    mc.player.setYRot(180);
                }
                case 76 -> seenMoved=0;
                case 89 -> {
                    check(seenMoved==0,"offscreen spawn submitted");
                    mc.player.setYRot(0);
                }
                case 105 -> {
                    check(seenMoved>=2,"spawn ghost didn't reappear");
                    server.execute(()->{var sp=server.getPlayerList().getPlayer(pid);sp.level().getEntity(firstId).setInvisible(true);});
                }
                case 119 -> seenMoved=0;
                case 129 -> {
                    check(seenMoved==0, "queued invisible spawn was still drawn");
                    server.execute(()->{var sp=server.getPlayerList().getPlayer(pid);sp.level().getEntity(firstId).setInvisible(false);});
                }
                case 144 -> {
                    check(seenMoved>=2,"received visibility restoration did not draw");
                    server.execute(()->{var sp=server.getPlayerList().getPlayer(pid);sp.level().getEntity(firstId).discard();});
                }
                case 159 -> { seenMoved=0; }
                case 169 -> {
                    check(seenMoved==0 && mc.level.getEntity(firstId)==null,"removed queued spawn persisted");
                    server.execute(()->{
                        var sp=server.getPlayerList().getPlayer(pid); var pig=EntityTypes.PIG.create(sp.level(),EntitySpawnReason.COMMAND);
                        pig.setNoAi(true); pig.setPersistenceRequired(); pig.setPos(start.x,start.y,start.z);
                        sp.level().addFreshEntity(pig); secondId=pig.getId();
                    }); seenStart=0;
                }
                case 187 -> {
                    check(secondId!=0 && seenStart>=2 && mc.level.getEntity(secondId)==null,"second held spawn missing");
                    hold(mc,false);
                }
                case 202 -> seenStart=0;
                case 216 -> {
                    check(mc.level.getEntity(secondId)!=null && seenStart==0,"release duplicated queued spawn preview");
                    hold(mc,true); seenMoved=0;
                }
                case 222 -> server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(pid); var pig=EntityTypes.PIG.create(sp.level(),EntitySpawnReason.COMMAND);
                    pig.setNoAi(true); pig.setPersistenceRequired(); pig.setPos(moved.x,moved.y,moved.z);
                    sp.level().addFreshEntity(pig);
                });
                case 237 -> { check(seenMoved>0, "teardown verification lacks queued spawn");
// @since 26.2
                    quitting=true; mc.disconnect(new TitleScreen(),false); mc.gui.setScreen(new TitleScreen());}
// @else
//|                    quitting=true; mc.disconnect(new TitleScreen(),false); mc.setScreen(new TitleScreen());}
// @end
            }
        } catch(Throwable ex) { throw new AssertionError("spawn diagnostic regression",ex); }
    }
}

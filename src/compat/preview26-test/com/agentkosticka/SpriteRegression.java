package com.agentkosticka;

import java.util.Arrays;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;

public final class SpriteRegression implements ClientModInitializer {
    static SpriteRegression active;
    volatile int itemId, xpId;
    volatile Vec3 itemStart,orbStart,itemMoved,orbMoved;
    int tick, initialItem, initialOrb,movedItem,movedOrb, itemAlpha,orbAlpha, anyItem,anyOrb;
    Vec3 lastItem,lastOrb,knownItemBaseline,knownOrbBaseline;
    boolean started;
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void itemOpacity(int alpha) {if(active!=null && alpha==166)active.itemAlpha++;}
    public static void orbOpacity(int alpha) {if(active!=null && alpha==166)active.orbAlpha++;}
    public static void submitted(EntityRenderState state) {
        var a=active;if(a==null || !GhostRenderState.isGhost(state) || GhostRenderState.alpha(state)!=166)return;
        var pos=new Vec3(state.x,state.y,state.z);
        if(state instanceof ItemEntityRenderState item && item.count==3 && !item.item.isEmpty()) {
            a.anyItem++; a.lastItem=pos;
            if(a.itemStart!=null && pos.distanceToSqr(a.itemStart)<0.3)a.initialItem++;
            if(a.itemMoved!=null && pos.distanceToSqr(a.itemMoved)<0.3)a.movedItem++;
        }
        if(state instanceof ExperienceOrbRenderState orb && orb.icon==4) {
            a.anyOrb++; a.lastOrb=pos;
            if(a.orbStart!=null && pos.distanceToSqr(a.orbStart)<0.3)a.initialOrb++;
            if(a.orbMoved!=null && pos.distanceToSqr(a.orbMoved)<0.3)a.movedOrb++;
        }
    }
    private static void hold(Minecraft mc, boolean enabled){
        Arrays.stream(mc.options.keyMappings).filter(k->k.getName().equals("key.delaypackets.keybinding.hold.incoming"))
                .findFirst().orElseThrow().setDown(enabled);
    }
    public void onInitializeClient(){active=this;ClientTickEvents.END_CLIENT_TICK.register(this::run);}
    private void run(Minecraft mc){
        if(!started && ClientTestScreens.current(mc) instanceof TitleScreen && ClientTestScreens.ready(mc)){
            started=true;ClientTestWorld.open(mc);return;
        }
        if(mc.level==null||mc.player==null||ClientTestScreens.current(mc)!=null)return;
        var server=mc.getSingleplayerServer();var uid=mc.player.getUUID();
        mc.player.setYRot(0);mc.player.setXRot(10);
        switch(++tick){
            case 25 -> {PacketDelayClient.SETTINGS.showPending=true;PacketDelayClient.SETTINGS.serverItemsOpacity=65;PacketDelayClient.SETTINGS.serverExperienceOpacity=65;hold(mc,true);}
            case 30 -> server.execute(()->{
                var sp=server.getPlayerList().getPlayer(uid);
                itemStart=sp.position().add(-1,0,10);orbStart=sp.position().add(1,0,10);
                itemMoved=itemStart.add(0,0,2);orbMoved=orbStart.add(0,0,2);
                var item=new ItemEntity(sp.level(),itemStart.x,itemStart.y,itemStart.z,new ItemStack(Items.DIAMOND,20),0,0,0);
                item.setNoGravity(true);item.setNeverPickUp();item.setDeltaMovement(Vec3.ZERO);
                var orb=new ExperienceOrb(sp.level(),orbStart,Vec3.ZERO,37);
                orb.setNoGravity(true);orb.setDeltaMovement(Vec3.ZERO);
                sp.level().addFreshEntity(item);sp.level().addFreshEntity(orb);itemId=item.getId();xpId=orb.getId();
            });
            case 55 -> {
                check(itemId!=0 && xpId!=0 && mc.level.getEntity(itemId)==null && mc.level.getEntity(xpId)==null,"queued sprites entered live world");
                check(initialItem>0 && initialOrb>0,"native received sprite initial state missing item="+initialItem+" xp="+initialOrb);
                check(itemAlpha>0 && orbAlpha>0,"sprite opacity wrapper missing item="+itemAlpha+" xp="+orbAlpha);
                server.execute(()->{var sp=server.getPlayerList().getPlayer(uid);var item=sp.level().getEntity(itemId);var orb=sp.level().getEntity(xpId);
                    item.setPos(itemMoved.x,itemMoved.y,itemMoved.z);orb.setPos(orbMoved.x,orbMoved.y,orbMoved.z);
                    item.setDeltaMovement(Vec3.ZERO);orb.setDeltaMovement(Vec3.ZERO);
// @since 26.2
                    item.syncPosition=true;item.needsSync=true;orb.syncPosition=true;orb.needsSync=true;});
// @else
//|                    item.hurtMarked=true;item.needsSync=true;orb.hurtMarked=true;orb.needsSync=true;});
// @end
            }
            case 100 -> {
                check(movedItem>0 && movedOrb>0,"sprite motion not submitted item="+movedItem+" xp="+movedOrb+ " queue="+PendingView.packets(mc).stream().map(p->p.getClass().getSimpleName()).toList());
                PacketDelayClient.SETTINGS.showServerItems=false;
            }
            case 106 -> {anyItem=0;anyOrb=0;}
            case 116 -> {
                check(anyItem==0&&anyOrb>0,"item visibility toggle affected XP or left item visible item="+anyItem+" xp="+anyOrb+" last="+lastItem+"/"+lastOrb);
                PacketDelayClient.SETTINGS.showServerItems=true;PacketDelayClient.SETTINGS.serverExperienceOpacity=0;
            }
            case 122 -> {anyItem=0;anyOrb=0;}
            case 132 -> {
                check(anyItem>0&&anyOrb==0,"XP zero opacity affected item or left XP visible item="+anyItem+" xp="+anyOrb+" last="+lastItem+"/"+lastOrb);
                PacketDelayClient.SETTINGS.serverExperienceOpacity=65;
                server.execute(()->{var sp=server.getPlayerList().getPlayer(uid);sp.level().getEntity(itemId).discard();sp.level().getEntity(xpId).discard();});
            }
            case 140 -> {anyItem=0;anyOrb=0;}
            case 155 -> {
                check(anyItem==0&&anyOrb==0,"removed sprites remained visible");
                check(mc.level.getEntity(itemId)==null&&mc.level.getEntity(xpId)==null,"sprites installed in held world");
                initialItem=0;initialOrb=0;
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(uid);
                    var item=new ItemEntity(sp.level(),itemStart.x,itemStart.y,itemStart.z,new ItemStack(Items.DIAMOND,20),0,0,0);
                    item.setNoGravity(true);item.setNeverPickUp();item.setDeltaMovement(Vec3.ZERO);
                    var orb=new ExperienceOrb(sp.level(),orbStart,Vec3.ZERO,37);orb.setNoGravity(true);orb.setDeltaMovement(Vec3.ZERO);
                    sp.level().addFreshEntity(item);sp.level().addFreshEntity(orb);itemId=item.getId();xpId=orb.getId();
                });
            }
            case 175 -> {
                check(initialItem>0&&initialOrb>0&&mc.level.getEntity(itemId)==null&&mc.level.getEntity(xpId)==null,"second sprite spawn missing");
                hold(mc,false);
            }
            case 188 -> {anyItem=0;anyOrb=0;}
            case 200 -> {
                check(mc.level.getEntity(itemId) instanceof ItemEntity && mc.level.getEntity(xpId) instanceof ExperienceOrb,"release did not install real sprites");
                check(anyItem==0&&anyOrb==0,"released sprites duplicated as ghosts "+anyItem+"/"+anyOrb);
                knownItemBaseline=mc.level.getEntity(itemId).position();
                knownOrbBaseline=mc.level.getEntity(xpId).position();
                hold(mc,true);movedItem=0;movedOrb=0;
            }
            case 205 -> server.execute(()->{var sp=server.getPlayerList().getPlayer(uid);var item=sp.level().getEntity(itemId);var orb=sp.level().getEntity(xpId);
                item.setPos(itemMoved.x,itemMoved.y,itemMoved.z);orb.setPos(orbMoved.x,orbMoved.y,orbMoved.z);
                    item.setDeltaMovement(Vec3.ZERO);orb.setDeltaMovement(Vec3.ZERO);
// @since 26.2
                    item.syncPosition=true;item.needsSync=true;orb.syncPosition=true;orb.needsSync=true;});
// @else
//|                    item.hurtMarked=true;item.needsSync=true;orb.hurtMarked=true;orb.needsSync=true;});
// @end
            case 247 -> {
                check(movedItem>0&&movedOrb>0,"known delivered sprites did not preview held movement "+movedItem+"/"+movedOrb);
                var liveItem=mc.level.getEntity(itemId).position();var liveOrb=mc.level.getEntity(xpId).position();
                check(liveItem.subtract(itemMoved).horizontalDistance()>0.8 && liveOrb.subtract(orbMoved).horizontalDistance()>0.8,
                    "live sprite reached withheld target; baseline="+knownItemBaseline+"/"+knownOrbBaseline+" live="+liveItem+"/"+liveOrb+" target="+itemMoved+"/"+orbMoved);
                System.out.println("SPRITE HELD LIVE baseline="+knownItemBaseline+"/"+knownOrbBaseline+" live="+liveItem+"/"+liveOrb+" target="+itemMoved+"/"+orbMoved);
                hold(mc,false);
            }
            case 262 -> {anyItem=0;anyOrb=0;}
            case 275 -> {
                var deliveredItem=mc.level.getEntity(itemId).getPositionCodec().getBase();
                var deliveredOrb=mc.level.getEntity(xpId).getPositionCodec().getBase();
                check(deliveredItem.distanceToSqr(itemMoved)<0.3&&deliveredOrb.distanceToSqr(orbMoved)<0.3,
                    "known sprite server position codecs did not converge delivered="+deliveredItem+"/"+deliveredOrb+" target="+itemMoved+"/"+orbMoved);
                System.out.println("SPRITE RELEASE CODECS "+deliveredItem+"/"+deliveredOrb);

                check(anyItem==0&&anyOrb==0,"known sprite ghost duplicated after release "+anyItem+"/"+anyOrb);
                active=null;
                System.out.println("SPRITE REGRESSION PASS: actual diamond and XP models, motion, independent opacity/toggles, remove, release and known-sprite convergence");
                mc.stop();
            }
        }
    }
}

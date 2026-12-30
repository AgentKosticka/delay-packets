package com.agentkosticka;
import com.agentkosticka.mixin.ConnectionAccess;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;
import io.netty.channel.*;
import java.util.*;

/** Offline, opt-in regression. Decode each received movement once and compare the same packet identity. */
public final class RelativeSequenceRegression implements ClientModInitializer {
  int t,reports,bad,reads,rel,sync,titleTicks; boolean quitting; double max; boolean started; volatile int pig;
  final Map<Packet<?>,Vec3> expected=Collections.synchronizedMap(new IdentityHashMap<>());
  final Set<Packet<?>> counted=Collections.newSetFromMap(new IdentityHashMap<>());
  final VecDeltaCodec ref=new VecDeltaCodec();
  java.lang.reflect.Field id;
  public void onInitializeClient() { try{id=ClientboundMoveEntityPacket.class.getDeclaredField("entityId");id.setAccessible(true);}catch(Exception e){throw new RuntimeException(e);} ClientTickEvents.END_CLIENT_TICK.register(this::run); }
  void observe(Packet<?> p) throws Exception {
      if(p instanceof ClientboundBundlePacket a){for(var child:a.subPackets())observe(child);return;}
      if(p instanceof ClientboundMoveEntityPacket m && id.getInt(m)==pig && m.hasPosition()){
// @since 26.3
          var pos=m.getPositionDelta().decode(ref).endPosition(); ref.setBase(pos);expected.put(p,pos);rel++;
// @else
//|          var pos=ref.decode(m.getXa(),m.getYa(),m.getZa()); ref.setBase(pos);expected.put(p,pos);rel++;
// @end
      } else if(p instanceof ClientboundEntityPositionSyncPacket s && s.id()==pig){
// @since 26.3
          ref.setBase(s.position().endPosition());expected.put(p,ref.getBase());sync++;
// @else
//|          ref.setBase(s.values().position());expected.put(p,ref.getBase());sync++;
// @end
      } else if(p instanceof ClientboundTeleportEntityPacket a && a.id()==pig){
          var start=new PositionMoveRotation(ref.getBase(),Vec3.ZERO,0,0);
          var v=PositionMoveRotation.calculateAbsolute(start,a.change(),a.relatives());
          ref.setBase(v.position());expected.put(p,ref.getBase());
      }
  }
  void report(Minecraft mc) throws Exception {
    for(var f:mc.levelExtractor.getClass().getDeclaredFields()) {
      if(!f.getName().contains("delayPackets$entities"))continue;
      f.setAccessible(true); var items=(Map<?,?>)f.get(mc.levelExtractor);
      var e=mc.level.getEntity(pig);
      if(e==null) continue;
      var p=(PendingMotion.Target)items.get(e);
      if(p==null||p.movement()==null)continue;
      var truth=expected.get(p.movement()); if(truth==null)continue;
      boolean newToken=counted.add(p.movement());
      reads++; if(newToken) reports++;
      var delta=p.aim().position().distanceTo(truth);
      if(delta>0.01) {if(newToken)bad++; if(delta>max){max=delta; System.out.println("INDEPENDENT_RELATIVE expected="+truth+" actual-estimate="+p.aim().position()+" extra="+delta);}}
    }
  }
  void run(Minecraft mc){
    try{
      if(quitting) {
        if(mc.level == null && ++titleTicks == 10) {
          int checked=0;
          for(var f:mc.levelExtractor.getClass().getDeclaredFields()) {
            if (!(f.getName().endsWith("delayPackets$lastSnapshot") || f.getName().endsWith("delayPackets$entities")
                    || f.getName().endsWith("delayPackets$motions") || f.getName().endsWith("delayPackets$blocks"))) continue;
            f.setAccessible(true); Object v=f.get(mc.levelExtractor); checked++;
            if (v instanceof java.util.Collection<?> xs && !xs.isEmpty() || v instanceof Map<?,?> xs2 && !xs2.isEmpty())
              throw new AssertionError("Retained play-world state on title screen: " + f.getName());
          }
          if(checked != 4) throw new AssertionError("Missing teardown probes: " + checked);
          System.out.println("RELATIVE/DISCONNECT PASS: " + reports + " moving packet identities; all four caches empty at title");
          mc.stop();
        }
        return;
      }
      if(!started&&ClientTestScreens.current(mc) instanceof TitleScreen&&ClientTestScreens.ready(mc)){started=true;ClientTestWorld.open(mc);return;}
      if(mc.player==null||mc.level==null||ClientTestScreens.current(mc)!=null)return;
      var server=mc.getSingleplayerServer(); var pid=mc.player.getUUID();
      ++t;
      if(t==15) server.execute(()->{var sp=server.getPlayerList().getPlayer(pid);var p=EntityTypes.PIG.create(sp.level(),EntitySpawnReason.COMMAND);p.setNoAi(true);p.setPos(sp.getX()+1,sp.getY(),sp.getZ()+4);sp.level().addFreshEntity(p);pig=p.getId();});
      if(t==40){
        var entity=mc.level.getEntity(pig); ref.setBase(entity.getPositionCodec().getBase());
        var conn=mc.getConnection().getConnection();var ch=((ConnectionAccess)conn).delayPackets$channel();
        ch.eventLoop().execute(()->{var pl=ch.pipeline();pl.addBefore(pl.context(conn).name(),"review-read-observer",new ChannelInboundHandlerAdapter(){
          @Override public void channelRead(ChannelHandlerContext ctx,Object msg)throws Exception{if(msg instanceof Packet<?> p)observe(p);ctx.fireChannelRead(msg);}
        });});
        PacketDelayClient.SETTINGS.incomingDelayMs=250;
      }
      if(t>=55&&t<=155) {
        server.execute(()->{var sp=server.getPlayerList().getPlayer(pid);var pigEntity=sp.level().getEntity(pig); pigEntity.setPos(pigEntity.getX()+0.125,pigEntity.getY(),pigEntity.getZ());});
        report(mc);
      }
      if(t==160) {
        System.out.println("INDEPENDENT_RELATIVE completed tokens="+reports+" mismatched="+bad+" maximum="+max+" reads="+reads+" rawRelative="+rel+" rawSync="+sync);
        if(reports < 10 || bad != 0 || rel < 10) throw new AssertionError("Missing or incorrectly decoded relative samples");
// @since 26.2
        quitting=true; mc.disconnect(new TitleScreen(),false); mc.gui.setScreen(new TitleScreen());
// @else
//|        quitting=true; mc.disconnect(new TitleScreen(),false); mc.setScreen(new TitleScreen());
// @end
      }
    }catch(Throwable e){throw new AssertionError("Relative/detach regression",e);}
  }
}

package com.agentkosticka;

import com.agentkosticka.mixin.ConnectionAccess;
import com.mojang.blaze3d.platform.InputConstants;
import me.shedaniel.clothconfig2.gui.AbstractConfigScreen;
import me.shedaniel.clothconfig2.gui.entries.TextFieldListEntry;
import me.shedaniel.clothconfig2.gui.entries.KeyCodeEntry;
import me.shedaniel.clothconfig2.api.ModifierKeyCode;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;

import java.util.Arrays;
import java.util.List;

public final class ClientTest implements ClientModInitializer {
    private static Entity drawn;
    private static EntityRenderState drawnState;
    private int tick;
    private boolean started;
    private double origin;
    private volatile double serverZ = Double.NaN;
    private DelayHandler stressHandler;
    private long stressStarted, lossStarted;
    private int stressTicks, lossTicks, peakQueue;
    private volatile int pigId;
    private volatile BlockPos changed;
    private double oldPigX;

    public static void rendered(Entity entity) { if (entity instanceof RemotePlayer) drawn = entity; }
    public static void rendered(Entity entity, EntityRenderState state) {
        if (entity instanceof RemotePlayer) { drawn = entity; drawnState = state; }
    }

    public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::run); }

    private static KeyMapping key(Minecraft client, String action) {
        return Arrays.stream(client.options.keyMappings)
                .filter(key -> key.getName().equals("key.delaypackets.keybinding." + action))
                .findFirst().orElseThrow();
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private static Entity ghost() {
        var items = Ghost.render(List.of()).iterator();
        Entity model = items.hasNext() ? items.next() : null;
        check(!items.hasNext(), "duplicate ghost"); return model;
    }

    private static TextFieldListEntry<?> field(AbstractConfigScreen screen, String suffix) {
        return screen.getCategorizedEntries().get(Component.translatable("delaypackets.sim.tab")).stream()
                .filter(row -> row.getFieldName().equals(Component.translatable("delaypackets.sim." + suffix)))
                .map(row -> (TextFieldListEntry<?>) row).findFirst().orElseThrow();
    }

    private void profile(Minecraft client, NetworkProfile next, boolean testKeys) {
        var parent = ClientTestScreens.current(client);
        var screen = (AbstractConfigScreen) new Menu().getModConfigScreenFactory().create(parent);
        ClientTestScreens.show(client, screen);
        var out = field(screen,"out.delay"); var in = field(screen,"in.delay");
        var outLoss = field(screen,"out.loss"); var inLoss = field(screen,"in.loss");
        out.setValue("5001"); check(out.getConfigError().isPresent(),"invalid delay accepted");
        inLoss.setValue("100.01"); check(inLoss.getConfigError().isPresent(),"invalid loss accepted");
        out.setValue(Integer.toString(next.outgoingDelayMs())); in.setValue(Integer.toString(next.incomingDelayMs()));
        outLoss.setValue(Double.toString(next.outgoingLossPercent())); inLoss.setValue(Double.toString(next.incomingLossPercent()));
        field(screen,"out.messages").setValue(Integer.toString(next.buffers().outgoingMessages()));
        field(screen,"in.messages").setValue(Integer.toString(next.buffers().incomingMessages()));
        field(screen,"out.memory").setValue(Integer.toString(next.buffers().outgoingMiB()));
        field(screen,"in.memory").setValue(Integer.toString(next.buffers().incomingMiB()));
        if (testKeys) {
            var keys = screen.getCategorizedEntries().get(Component.literal("General")).stream()
                    .filter(e -> e instanceof KeyCodeEntry).map(e -> (KeyCodeEntry)e).toList();
            check(keys.size()==5,"five key bindings absent");
            var binding = keys.stream().filter(k -> k.getFieldName().equals(Component.translatable(key(client,"hold.outgoing").getName())))
                    .findFirst().orElseThrow();
            var value = binding.getValue().copy();
            value.setKeyCode(InputConstants.getKey("key.keyboard.f7")); binding.setValue(value);
        }
        screen.saveAll(false); ClientTestScreens.show(client,parent);
        check(PacketDelayClient.SETTINGS.network().equals(next),"incorrect Cloth settings");
        check(Settings.load(PacketDelayClient.FILE).network().equals(next),"settings not persisted");
        if (testKeys) {
            check(key(client,"hold.outgoing").saveString().equals("key.keyboard.f7"),"key binding not updated");
            key(client,"hold.outgoing").setKey(InputConstants.getKey("key.keyboard.r")); KeyMapping.resetMapping();
            client.options.save();
            System.out.println("KEYBINDS PASS: five actual vanilla bindings in General");
        }
    }

    private DelayHandler handler(Minecraft mc) {
        return ((ConnectionAccess)mc.getConnection().getConnection()).delayPackets$channel().pipeline().get(DelayHandler.class);
    }

    private void run(Minecraft client) {
        if (!started && ClientTestScreens.current(client) instanceof TitleScreen && ClientTestScreens.ready(client)) {
            started = true;
            profile(client,new NetworkProfile(140,320,0.5,2.5,new BufferLimits(0,512,32,0)),true);
            profile(client,NetworkProfile.NONE,false);
            System.out.println("DELAY MENU PASS: validation, persistence and keybindings");
            ClientTestWorld.open(client);
        }
        if (client.player == null || client.level == null || ClientTestScreens.current(client) != null) return;
        var player = client.player; var server = client.getSingleplayerServer(); var id = player.getUUID();
        switch (++tick) {
            case 25 -> {
                check(ghost()==null,"unexpected ghost before activation");
                origin=player.getZ();
                player.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.DIAMOND_HELMET));
                player.setYRot(-720); player.setXRot(10);
                key(client,"hold.outgoing").setDown(true); key(client,"hold.incoming").setDown(true);
                ClientTestHitboxes.enable(client);
            }
            case 29 -> {
                check(ghost()==null,"coincident ghost not culled");
                player.setPos(player.getX(),player.getY(),origin-3);
                server.execute(()->server.getPlayerList().getPlayer(id).connection.send(new ClientboundSetExperiencePacket(0.5f,42,17)));
            }
            case 36 -> server.execute(()->serverZ=server.getPlayerList().getPlayer(id).getZ());
            case 44 -> {
                check(player.experienceLevel!=17,"incoming not held");
                check(Math.abs(serverZ-origin)<0.01,"outgoing not held");
                check(ghost()!=null && Math.abs(ghost().getZ()-origin)<0.01,"held ghost moved");
                RemotePlayer model=(RemotePlayer)ghost();
                check(model.getItemBySlot(EquipmentSlot.HEAD).getItem()==Items.DIAMOND_HELMET,"ghost equipment snapshot missing");
                check(model.getId()!=player.getId() && client.level.getEntity(model.getId())==null,"ghost in world");
                for (var part:PlayerModelPart.values()) check(model.isModelPartShown(part)==player.isModelPartShown(part),"outer skin part missing");
                check(model.getSkin().equals(player.getSkin()),"wrong ghost skin");
                check(drawn==model && drawnState instanceof AvatarRenderState,"ghost never rendered");
                check(GhostRenderState.isGhost(drawnState),"translucent render state not marked");
                check(client.crosshairPickEntity!=model,"targetable ghost");
                net.minecraft.client.Screenshot.grab(client,false);
                player.setItemSlot(EquipmentSlot.HEAD,ItemStack.EMPTY);
                key(client,"hold.incoming").setDown(false);
            }
            case 50 -> {
                check(player.experienceLevel==17,"incoming replay failed");
                key(client,"hold.outgoing").setDown(false);
            }
            case 63 -> {
                check(ghost()==null,"ghost survived release"); key(client,"delay.outgoing").setDown(true);
            }
            case 67 -> {
                check(ghost()==null,"timed coincident ghost rendered");
                player.setPos(player.getX(),player.getY(),origin-5);
            }
            case 75 -> check(ghost()!=null,"timed ghost absent");
            case 100 -> {
                check(ghost()==null,"ghost did not converge/cull");
                key(client,"delay.outgoing").setDown(false);
                System.out.println("GHOST PASS: skin layers, cull, interpolation, independent render-only model");
                server.execute(()-> {
                    var sp=server.getPlayerList().getPlayer(id);
                    var pig=EntityTypes.PIG.create(sp.level(),EntitySpawnReason.COMMAND);
                    pig.setNoAi(true); pig.setPos(sp.getX()+1,sp.getY(),sp.getZ()+4);
                    sp.level().addFreshEntity(pig); pigId=pig.getId();
                    changed=BlockPos.containing(sp.getX()-1,sp.getY(),sp.getZ()+4);
                });
            }
            case 120 -> {
                check(pigId!=0 && client.level.getEntity(pigId)!=null,"test pig not present");
                oldPigX=client.level.getEntity(pigId).getX();
                profile(client,new NetworkProfile(5000,5000,0,0),false);
            }
            case 124 -> {
                stressHandler=handler(client); check(stressHandler!=null,"missing handler");
                stressStarted=System.nanoTime();
                server.execute(()-> {
                    var sp=server.getPlayerList().getPlayer(id);
                    var pig=sp.level().getEntity(pigId);
                    pig.setPos(pig.getX()+2,pig.getY(),pig.getZ());
                    sp.level().setBlockAndUpdate(changed,Blocks.STONE.defaultBlockState());
                });
            }
            default -> {
                if(tick>124 && stressStarted!=0 && lossStarted==0) {
                    check(handler(client)==stressHandler && !stressHandler.resetRequested(),"stress reset: "+stressHandler.resetReason());
                    peakQueue=Math.max(peakQueue,stressHandler.pendingCount());
                    if(stressTicks++ < 120) {
                        server.execute(()->{
                            var sp=server.getPlayerList().getPlayer(id);
                            var conn=sp.connection;
                            for(int i=0;i<80;i++) conn.send(new ClientboundSetExperiencePacket(0.5f,i,20));
                            if (sp.tickCount % 10 == 0) {
                                var chunk=sp.level().getChunkAt(sp.blockPosition());
                                conn.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                                        chunk,sp.level().getLightEngine(),null,null));
                            }
                        });
                    }
                    if(stressTicks==35) {
                        check(PendingView.allowed(client),"local overlay disabled");
                        check(Math.abs(client.level.getEntity(pigId).getX()-oldPigX)<0.2,"queued movement affected live entity");
                        check(!client.level.getBlockState(changed).is(Blocks.STONE),"queued block affected live world");
                        check(!PendingView.packets(client).isEmpty(),"no pending snapshot");
                        net.minecraft.client.Screenshot.grab(client,false);
                    }
                    if (System.nanoTime()-stressStarted > 30_000_000_000L && stressTicks>160) {
                        System.out.println("FIVE SECOND PASS: 30s real integrated session; queue peak "+peakQueue);
                        profile(client,new NetworkProfile(0,0,2,2),false);
                        lossStarted=System.nanoTime();
                    }
                } else if (lossStarted!=0) {
                    check(handler(client)==stressHandler && !stressHandler.resetRequested(),"2% reset: "+stressHandler.resetReason());
                    if(lossTicks++ < 120) {
                        server.execute(()->{
                            var conn=server.getPlayerList().getPlayer(id).connection;
                            for(int i=0;i<20;i++) conn.send(new ClientboundSetExperiencePacket(0.5f,i,30));
                        });
                    }
                    if (System.nanoTime()-lossStarted > 12_000_000_000L) {
                        check(player.experienceLevel==30,"retry stream not delivered");
                        profile(client,NetworkProfile.NONE,false);
                        System.out.println("DELAY CLIENT PASS: 5s both ways, 2% loss retries, skin/cull, local pending updates");
                        client.stop();
                    }
                }
            }
        }
    }
}

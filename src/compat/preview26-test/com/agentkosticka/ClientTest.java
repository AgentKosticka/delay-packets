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
    private static AvatarRenderState submittedPlayer;
    private static boolean positionSinceTickEnd;
    private AvatarRenderState heldFrame, flyingFrame;
    private long longHoldStarted;
    private boolean releasedLongHold;
    private int tick;
    private boolean started, joined;
    private double origin;
    private volatile double serverZ = Double.NaN;
    private DelayHandler stressHandler;
    private long stressStarted, lossStarted;
    private int stressTicks, lossTicks, peakQueue;
    private volatile int pigId, slimeId, snowId, sheepId, catId;
    private static volatile int slimeAlpha, snowAlpha, sheepModelAlpha, catModelAlpha, slimeModelAlpha, blockLayerAlpha;
    private static volatile double renderedPigX = Double.NaN;
    private volatile double targetPigX;
    private volatile BlockPos changed;
    private double oldPigX;

    public static void layer(EntityRenderState state, boolean slime) {
        if (!GhostRenderState.isGhost(state)) return;
        if (slime) slimeAlpha = GhostRenderState.alpha(state);
        else snowAlpha = GhostRenderState.alpha(state);
    }

    public static void submittedLayerBlock(net.minecraft.client.renderer.rendertype.RenderType type, int[] tints) {
        check(type.hasBlending() && tints.length > 0, "block layer not translucent");
        blockLayerAlpha=tints[0] >>> 24;
    }

    public static void submittedLayerModel(Object state, int color, net.minecraft.client.renderer.rendertype.RenderType type) {
        check(type.hasBlending(), "layer rendered without alpha blending");
        int alpha = color >>> 24;
        if (state instanceof net.minecraft.client.renderer.entity.state.SheepRenderState) sheepModelAlpha=alpha;
        if (state instanceof net.minecraft.client.renderer.entity.state.CatRenderState) catModelAlpha=alpha;
        if (state instanceof net.minecraft.client.renderer.entity.state.SlimeRenderState) slimeModelAlpha=alpha;
    }

    public static void checkPacket(net.minecraft.network.protocol.Packet<?> packet) {
        if (packet instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) positionSinceTickEnd=false;
        if (!(packet instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket move)) return;
        if (move.hasPosition()) {
            check(!positionSinceTickEnd,"test generated two positions in one client tick");
            positionSinceTickEnd=true;
        }
        double x=move.getX(0), y=move.getY(0), z=move.getZ(0);
        float yaw=move.getYRot(0), pitch=move.getXRot(0);
        check(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Float.isFinite(yaw) && Float.isFinite(pitch),
                "vanilla produced invalid test movement: "+x+","+y+","+z+" / "+yaw+","+pitch);
    }

    public static void submittedGhost(EntityRenderState state) {
        SpawnSequenceRegression.submitted(state);
        if (GhostRenderState.isGhost(state) && state.entityType == EntityTypes.PIG) renderedPigX = state.x;
        if (GhostRenderState.isGhost(state) && state instanceof AvatarRenderState avatar) submittedPlayer = avatar;
    }

    public static void rendered(Entity entity) { if (entity instanceof RemotePlayer) drawn = entity; }
    public static void rendered(Entity entity, EntityRenderState state) {
        rendered(entity);
    }

    public void onInitializeClient() {
        if (Boolean.getBoolean("delayPackets.blockPredictionRegression")) {
            new BlockPredictionRegression().onInitializeClient(); return;
        }
        if (Boolean.getBoolean("delayPackets.spriteRegression")) {
            new SpriteRegression().onInitializeClient(); return;
        }
        if (Boolean.getBoolean("delayPackets.outgoingInterpolationRegression")) {
            new OutgoingInterpolationRegression().onInitializeClient(); return;
        }
        if (Boolean.getBoolean("delayPackets.frustumRegression")) {
            new FrustumRegression().onInitializeClient(); return;
        }
        if (Boolean.getBoolean("delayPackets.spawnRegression")) {
            new SpawnSequenceRegression().onInitializeClient(); return;
        }
        if (Boolean.getBoolean("delayPackets.deathRegression")) {
            new DeathSequenceRegression().onInitializeClient(); return;
        }
        if (Boolean.getBoolean("delayPackets.relativeRegression")) {
            new RelativeSequenceRegression().onInitializeClient(); return;
        }
        if (Boolean.getBoolean("delayPackets.captureRegression")) {
            new GhostCaptureRegression().onInitializeClient();
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(this::run);
    }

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
        return screen.getCategorizedEntries().values().stream().flatMap(java.util.Collection::stream)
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
            var tabs = screen.getCategorizedEntries();
            check(tabs.size() == 4 && tabs.containsKey(Component.translatable("delaypackets.sim.buffers"))
                    && tabs.containsKey(Component.translatable("delaypackets.sim.ghosts")), "missing config tabs");
            check(tabs.get(Component.translatable("delaypackets.sim.buffers")).stream()
                    .filter(e -> e instanceof TextFieldListEntry<?>).count() == 4, "buffer fields not on their own tab");
            var ghostEntries = tabs.get(Component.translatable("delaypackets.sim.ghosts"));
            for (var entry : ghostEntries) {
                if (entry instanceof me.shedaniel.clothconfig2.gui.entries.IntegerSliderEntry slider)
                    slider.setValue(entry.getFieldName().equals(Component.translatable("delaypackets.sim.player.opacity")) ? 30 : 65);
                if (entry instanceof me.shedaniel.clothconfig2.gui.entries.BooleanListEntry toggle) {
                    net.minecraft.client.gui.components.Button toggleButton;
                    try {
                        var field = me.shedaniel.clothconfig2.gui.entries.BooleanListEntry.class.getDeclaredField("buttonWidget");
                        field.setAccessible(true);
                        toggleButton = (net.minecraft.client.gui.components.Button)field.get(toggle);
                    } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                    boolean before = toggle.getValue();
// @since 26.4
                    toggleButton.onPress(new net.minecraft.client.input.KeyEvent(257,0,0,false));
// @else
//|                    toggleButton.onPress(new net.minecraft.client.input.KeyEvent(257,0,0));
// @end
                    check(toggle.getValue() != before, "ghost toggle did not change");
// @since 26.4
                    toggleButton.onPress(new net.minecraft.client.input.KeyEvent(257,0,0,false));
// @else
//|                    toggleButton.onPress(new net.minecraft.client.input.KeyEvent(257,0,0));
// @end
                    check(toggle.getValue() == before, "ghost toggle did not restore");
                }
            }
            var serverCategories = ghostEntries.stream()
                    .filter(e -> e instanceof me.shedaniel.clothconfig2.gui.entries.SubCategoryListEntry)
                    .map(e -> (me.shedaniel.clothconfig2.gui.entries.SubCategoryListEntry)e).findFirst().orElseThrow();
            check(!serverCategories.isExpanded() && serverCategories.getValue().size() == 5, "server ghost categories not expandable");
            serverCategories.setExpanded(true);
            int[] opacities = {65,12,0,45,90};
            for (var category : GhostAppearance.ServerCategory.values()) {
                var group = serverCategories.getValue().stream()
                        .filter(e -> e instanceof me.shedaniel.clothconfig2.gui.entries.SubCategoryListEntry sub
                                && sub.getCategoryName().equals(Component.translatable("delaypackets.sim.server.category." + category.label)))
                        .map(e -> (me.shedaniel.clothconfig2.gui.entries.SubCategoryListEntry)e).findFirst().orElseThrow();
                check(!group.isExpanded() && group.getValue().size() == 2, "category missing independent visible/opacity controls");
                group.setExpanded(true);
                var toggle = (me.shedaniel.clothconfig2.gui.entries.BooleanListEntry)group.getValue().get(0);
                var slider = (me.shedaniel.clothconfig2.gui.entries.IntegerSliderEntry)group.getValue().get(1);
                check(toggle.getValue(), "category default disabled: " + category);
                slider.setValue(opacities[category.ordinal()]);
                if (category == GhostAppearance.ServerCategory.ITEMS) {
                    try {
                        var field = me.shedaniel.clothconfig2.gui.entries.BooleanListEntry.class.getDeclaredField("buttonWidget");
                        field.setAccessible(true);
// @since 26.4
                        ((net.minecraft.client.gui.components.Button)field.get(toggle)).onPress(new net.minecraft.client.input.KeyEvent(257,0,0,false));
// @else
//|                        ((net.minecraft.client.gui.components.Button)field.get(toggle)).onPress(new net.minecraft.client.input.KeyEvent(257,0,0));
// @end
                    } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                    check(!toggle.getValue(), "category toggle did not change");
                }
            }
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
            var saved = Settings.load(PacketDelayClient.FILE);
            check(saved.playerGhostOpacity == 30 && saved.showClone && saved.showPending, "master ghost settings did not persist");
            int[] opacities = {65,12,0,45,90};
            for (var category : GhostAppearance.ServerCategory.values()) {
                int opacity = opacities[category.ordinal()];
                boolean shown = category != GhostAppearance.ServerCategory.ITEMS;
                check(saved.opacity(category) == opacity && saved.shown(category) == shown, "category did not persist: " + category);
                check(GhostAppearance.serverAlpha(category) == (shown ? GhostAppearance.alpha(opacity) : 0), "category did not live apply: " + category);
                PacketDelayClient.SETTINGS.setOpacity(category,65);
                PacketDelayClient.SETTINGS.setShown(category,true);
            }
            PacketDelayClient.SETTINGS.save(PacketDelayClient.FILE);
            System.out.println("KEYBINDS PASS: five vanilla bindings; four tabs, expandable server categories, independent visibility and opacity");
        }
    }

    private DelayHandler handler(Minecraft mc) {
        return ((ConnectionAccess)mc.getConnection().getConnection()).delayPackets$channel().pipeline().get(DelayHandler.class);
    }

    private void run(Minecraft client) {
        if (!started && ClientTestScreens.current(client) instanceof TitleScreen && ClientTestScreens.ready(client)) {
            started = true;
            PendingGhostProbe.verifyMotion();
            profile(client,new NetworkProfile(140,320,0.5,2.5,new BufferLimits(0,512,32,0)),true);
            profile(client,NetworkProfile.NONE,false);
            System.out.println("DELAY MENU PASS: validation, persistence and keybindings");
            ClientTestWorld.open(client);
        }
        if (client.player == null || client.level == null) {
            check(!joined,"disconnected during the integrated test"); return;
        }
        if (ClientTestScreens.current(client) != null) return;
        joined=true;
        var player = client.player; var server = client.getSingleplayerServer(); var id = player.getUUID();
        switch (++tick) {
            case 24 -> {
                player.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.DIAMOND_HELMET));
                player.setYRot(-720); player.setXRot(10);
            }
            case 25 -> {
                check(ghost()==null,"unexpected ghost before activation");
                origin=player.getZ();
                key(client,"hold.outgoing").setDown(true); key(client,"hold.incoming").setDown(true);
                ClientTestHitboxes.enable(client);
            }
            case 29 -> {
                check(ghost()==null,"coincident ghost not culled");
                var sent = handler(client).sent();
                check(sent.frame() instanceof PlayerRenderSnapshot,"initial outbound pose not captured");
                heldFrame=((PlayerRenderSnapshot)sent.frame()).render(new AvatarRenderState());
                check(!heldFrame.isCrouching && heldFrame.headEquipment.is(Items.DIAMOND_HELMET),"initial historical standing equipment not preserved");
                player.setPos(player.getX(),player.getY(),origin-3);
                client.options.keyShift.setDown(true);
                player.setItemSlot(EquipmentSlot.HEAD,ItemStack.EMPTY);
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
                check(drawn==model && submittedPlayer != null,"ghost never rendered");
                check(GhostRenderState.isGhost(submittedPlayer) && GhostRenderState.alpha(submittedPlayer)==77,"player alpha did not apply");
                check(player.isCrouching() && !submittedPlayer.isCrouching && submittedPlayer.pose == heldFrame.pose,"live crouch leaked into historical frame");
                check(submittedPlayer.ageInTicks==heldFrame.ageInTicks && submittedPlayer.walkAnimationPos==heldFrame.walkAnimationPos
// @since 26.3
                        && submittedPlayer.swingAnimation==heldFrame.swingAnimation && submittedPlayer.bodyRot==heldFrame.bodyRot,
// @else
//|                        && submittedPlayer.attackTime==heldFrame.attackTime && submittedPlayer.bodyRot==heldFrame.bodyRot,
// @end
                        "historical animation advanced during hold");
                check(submittedPlayer.headEquipment.is(Items.DIAMOND_HELMET),"historical rendered equipment lost");
                client.options.keyShift.setDown(false);
                check(client.crosshairPickEntity!=model,"targetable ghost");
// @since 26.2
                net.minecraft.client.Screenshot.grab(client,false);
// @else
//|                net.minecraft.client.Screenshot.grab(client.gameDirectory,client.getMainRenderTarget(),msg -> {});
// @end
                player.setItemSlot(EquipmentSlot.HEAD,ItemStack.EMPTY);
                key(client,"hold.incoming").setDown(false);
            }
            case 45 -> PacketDelayClient.SETTINGS.showClone = false;
            case 47 -> { check(ghost()==null && PacketDelayClient.SETTINGS.showPending,"player toggle affected server ghosts"); PacketDelayClient.SETTINGS.showClone = true; }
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
                System.out.println("GHOST PASS: frozen pose, walk/swing frame, skin and equipment; cull and delayed position");
                client.debugEntries.setStatus(net.minecraft.client.gui.components.debug.DebugScreenEntries.ENTITY_HITBOXES,
                        net.minecraft.client.gui.components.debug.DebugScreenEntryStatus.NEVER);
                client.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.HIDDEN);
                server.execute(()-> {
                    var sp=server.getPlayerList().getPlayer(id);
                    var pig=EntityTypes.PIG.create(sp.level(),EntitySpawnReason.COMMAND);
                    pig.setNoAi(true); pig.setPos(sp.getX()+1,sp.getY(),sp.getZ()+4);
                    sp.level().addFreshEntity(pig); pigId=pig.getId();
                    var slime=EntityTypes.SLIME.create(sp.level(),EntitySpawnReason.COMMAND);
                    slime.setSize(2,true); slime.setNoAi(true); slime.setPersistenceRequired();
                    slime.setPos(sp.getX()-1.6,sp.getY(),sp.getZ()+5);
                    sp.level().addFreshEntity(slime); slimeId=slime.getId();
                    var snow=EntityTypes.SNOW_GOLEM.create(sp.level(),EntitySpawnReason.COMMAND);
                    snow.setNoAi(true); snow.setPumpkin(true); snow.setPos(sp.getX()-0.7,sp.getY(),sp.getZ()+5.3);
                    sp.level().addFreshEntity(snow); snowId=snow.getId();
                    var sheep=EntityTypes.SHEEP.create(sp.level(),EntitySpawnReason.COMMAND);
                    sheep.setNoAi(true); sheep.setColor(net.minecraft.world.item.DyeColor.BLUE); sheep.setSheared(false);
                    sheep.setPos(sp.getX()-3,sp.getY(),sp.getZ()+8);
                    sp.level().addFreshEntity(sheep); sheepId=sheep.getId();
                    var cat=EntityTypes.CAT.create(sp.level(),EntitySpawnReason.COMMAND);
                    cat.setNoAi(true); cat.setTame(true,false); cat.setOwner(sp);
                    cat.setPos(sp.getX()+3.2,sp.getY(),sp.getZ()+8);
                    sp.level().addFreshEntity(cat); catId=cat.getId();
                    changed=BlockPos.containing(sp.getX()-0.7,sp.getY(),sp.getZ()+3);
                });
            }
            case 120 -> {
                check(pigId!=0 && client.level.getEntity(pigId)!=null
                        && client.level.getEntity(slimeId)!=null && client.level.getEntity(snowId)!=null
                        && client.level.getEntity(sheepId)!=null && client.level.getEntity(catId)!=null,"test mobs not present");
                oldPigX=client.level.getEntity(pigId).getX();
                PendingGhostProbe.reset();
                key(client,"hold.incoming").setDown(true);
            }
            case 124 -> {
                server.execute(()-> {
                    var sp=server.getPlayerList().getPlayer(id); var level=sp.level();
                    var pig=level.getEntity(pigId); pig.setPos(pig.getX()+1.2,pig.getY(),pig.getZ()+1);
                    var slime=level.getEntity(slimeId); slime.setPos(slime.getX()-1.2,slime.getY(),slime.getZ()+.5);
                    var snow=level.getEntity(snowId); snow.setPos(snow.getX()+.8,snow.getY(),snow.getZ()+1.5);
                    var sheep=level.getEntity(sheepId); sheep.setPos(sheep.getX()-1.0,sheep.getY(),sheep.getZ()+.5);
                    var cat=level.getEntity(catId); cat.setPos(cat.getX()+1.0,cat.getY(),cat.getZ()+.5);
                    level.setBlockAndUpdate(changed,Blocks.STONE.defaultBlockState());
                    for (int i=0;i<2300;i++) sp.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(changed,Blocks.STONE.defaultBlockState()));
                });
            }
            case 140 -> {
                check(handler(client).pendingSnapshot().size()>2048, "long hold snapshot truncated");
                check(Math.abs(client.level.getEntity(pigId).getX()-oldPigX)<0.2,"held movement affected player world");
                check(!client.level.getBlockState(changed).is(Blocks.STONE),"held block affected live world");
                check(slimeAlpha==166 && snowAlpha==166 && blockLayerAlpha==166,"slime/snow block layers not submitted with server alpha: "+slimeAlpha+"/"+snowAlpha+"/"+blockLayerAlpha);
                check(!Double.isNaN(renderedPigX),"manual-only ghost not rendered");
                check(PendingGhostProbe.blockAt(changed,"block/stone",166),"stone ghost geometry never submitted");
                check(PendingGhostProbe.pigMovedBetween(oldPigX,oldPigX+1.2),"no intermediate animated pig ghost frame");
                check(slimeModelAlpha==166 && sheepModelAlpha==166 && catModelAlpha==166,
                        "generic slime/wool/collar alpha wrong: "+slimeModelAlpha+"/"+sheepModelAlpha+"/"+catModelAlpha);
// @since 26.2
                net.minecraft.client.Screenshot.grab(client,false);
// @else
//|                net.minecraft.client.Screenshot.grab(client.gameDirectory,client.getMainRenderTarget(),msg -> {});
// @end
                System.out.println("HOLD ONLY PASS: independent server ghosts; shell, pumpkin, wool, collar at 65%");
                PacketDelayClient.SETTINGS.incomingDelayMs=1000;
            }
            case 145 -> {
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(id); var pig=sp.level().getEntity(pigId);
                    pig.setPos(pig.getX()+0.7,pig.getY(),pig.getZ()+.7);
                    sp.level().setBlockAndUpdate(changed,Blocks.GOLD_BLOCK.defaultBlockState());
                });
            }
            case 153 -> PacketDelayClient.SETTINGS.incomingDelayMs=0;
            case 155 -> {
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(id); var pig=sp.level().getEntity(pigId);
                    pig.setPos(pig.getX()+0.6,pig.getY(),pig.getZ()+.8); targetPigX=pig.getX();
                    sp.level().setBlockAndUpdate(changed,Blocks.DIAMOND_BLOCK.defaultBlockState());
                });
            }
            case 165 -> PacketDelayClient.SETTINGS.showPending=false;
            case 168 -> {
                check(!PendingView.allowed(client) && PendingView.packets(client).isEmpty()
                        && PacketDelayClient.SETTINGS.showClone,"server toggle affected player ghost");
                PacketDelayClient.SETTINGS.showPending=true;
            }
            case 183 -> {
                check(PendingView.packets(client).stream().anyMatch(p -> p instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket b
                        && b.getPos().equals(changed) && b.getBlockState().is(Blocks.DIAMOND_BLOCK)), "new block after long hold missing");
                check(Math.abs(renderedPigX-targetPigX)<0.3,"held ghost froze after 2048 updates or delay toggle: "+renderedPigX+" vs "+targetPigX);
                check(PendingGhostProbe.blockAt(changed,"block/diamond_block",166),"latest diamond ghost geometry never submitted");
                check(Math.abs(client.level.getEntity(pigId).getX()-oldPigX)<0.2 && !client.level.getBlockState(changed).is(Blocks.DIAMOND_BLOCK),"held updates changed live world");
// @since 26.2
                net.minecraft.client.Screenshot.grab(client,false);
// @else
//|                net.minecraft.client.Screenshot.grab(client.gameDirectory,client.getMainRenderTarget(),msg -> {});
// @end
                key(client,"hold.incoming").setDown(false);
                System.out.println("HOLD TRANSITION PASS: latest entity/block after >2048 packets and delay off; independent toggles");
            }
            case 200 -> {
                check(client.level.getBlockState(changed).is(Blocks.DIAMOND_BLOCK),"release did not apply block");
                check(PendingView.packets(client).isEmpty(),"ghost snapshot survived release");
                oldPigX=client.level.getEntity(pigId).getX();
                server.execute(()-> {
                    var sp=server.getPlayerList().getPlayer(id);
                    sp.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.ELYTRA));
                    sp.teleportTo(sp.getX(),sp.getY()+25,sp.getZ());
                });
            }
            case 207 -> {
                check(player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA),"server did not equip elytra");
                check(player.tryToStartFallFlying(),"test player cannot start elytra flight");
                player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(player,
                        net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            }
            case 218 -> {
                check(player.isFallFlying(),"test player failed to start elytra flight");
                key(client,"hold.outgoing").setDown(true);
            }
            case 222 -> {
                var sent=handler(client).sent();
                check(sent.frame() instanceof PlayerRenderSnapshot,"flight frame not captured");
                flyingFrame=((PlayerRenderSnapshot)sent.frame()).render(new AvatarRenderState());
                check(flyingFrame.isFallFlying && flyingFrame.chestEquipment.is(Items.ELYTRA),"captured flight animation missing");
                player.stopFallFlying();
                player.setPose(net.minecraft.world.entity.Pose.STANDING);
                player.setItemSlot(EquipmentSlot.CHEST,ItemStack.EMPTY);
                player.getAbilities().flying=true; player.onUpdateAbilities();
                player.setDeltaMovement(0,0,0);
                player.setPos(sent.position().x(),sent.position().y(),sent.position().z()-4);
                player.setYRot(0); player.setXRot(0);
                submittedPlayer=null;
            }
            case 234 -> {
                check(!player.isFallFlying() && submittedPlayer!=null && submittedPlayer.isFallFlying,
                        "historical flight replaced by live standing animation");
                check(submittedPlayer.fallFlyingTimeInTicks==flyingFrame.fallFlyingTimeInTicks
                        && submittedPlayer.elytraRotX==flyingFrame.elytraRotX && submittedPlayer.elytraRotY==flyingFrame.elytraRotY
                        && submittedPlayer.chestEquipment.is(Items.ELYTRA),"elytra frame or equipment changed");
                System.out.println("FLIGHT FRAME PASS: frozen elytra pose survives live landing/equipment change");
// @since 26.2
                net.minecraft.client.Screenshot.grab(client,false);
// @else
//|                net.minecraft.client.Screenshot.grab(client.gameDirectory,client.getMainRenderTarget(),msg -> {});
// @end
                key(client,"hold.outgoing").setDown(false);
            }
            case 245 -> server.execute(()-> {
                var sp=server.getPlayerList().getPlayer(id);
                sp.stopFallFlying(); sp.getAbilities().flying=false; sp.onUpdateAbilities();
                sp.setItemSlot(EquipmentSlot.CHEST,ItemStack.EMPTY);
                sp.teleportTo(changed.getX()+0.7,changed.getY(),changed.getZ()-3);
            });
            case 254 -> {
                // The duration test must not accidentally hit the configurable queue caps
                // on a faster integrated server. Emergency guards still apply.
                profile(client,new NetworkProfile(0,0,0,0,new BufferLimits(0,0,0,0)),false);
                key(client,"hold.incoming").setDown(true); key(client,"hold.outgoing").setDown(true);
                longHoldStarted=System.nanoTime();
            }
            case 258 -> {
                server.execute(()->server.getPlayerList().getPlayer(id).connection.send(new ClientboundSetExperiencePacket(0.5f,42,18)));
            }
            case 260 -> {
                check(handler(client)!=null && !handler(client).resetRequested(),"long hold not active");
            }
            default -> {
                if (longHoldStarted!=0 && !releasedLongHold) {
                    check(handler(client)!=null && !handler(client).resetRequested(),"manual hold reset: "+(handler(client)==null?"missing":handler(client).resetReason()));
                    check(player.experienceLevel!=18,"incoming update released during long hold");
                    if (System.nanoTime()-longHoldStarted>35_000_000_000L) {
                        key(client,"hold.incoming").setDown(false); key(client,"hold.outgoing").setDown(false);
                        releasedLongHold=true;
                        System.out.println("LONG HOLD PASS: both directions >35s, no time limit");
                    }
                } else if (releasedLongHold && stressStarted==0) {
                    if (player.experienceLevel==18) {
                        profile(client,new NetworkProfile(5000,5000,0,0,new BufferLimits(0,0,0,0)),false);
                        stressStarted=-1;
                    } else check(System.nanoTime()-longHoldStarted < 40_000_000_000L,"long hold replay did not arrive");
                } else if (stressStarted==-1) {
                    stressHandler=handler(client); check(stressHandler!=null,"missing handler");
                    stressStarted=System.nanoTime();
                    server.execute(()-> {
                        var sp=server.getPlayerList().getPlayer(id);
                        var pig=sp.level().getEntity(pigId);
                        pig.setPos(pig.getX()+2,pig.getY(),pig.getZ());
                        sp.level().setBlockAndUpdate(changed,Blocks.STONE.defaultBlockState());
                    });
                } else if(stressStarted>0 && lossStarted==0) {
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
// @since 26.2
                        net.minecraft.client.Screenshot.grab(client,false);
// @else
//|                        net.minecraft.client.Screenshot.grab(client.gameDirectory,client.getMainRenderTarget(),msg -> {});
// @end
                    }
                    if (System.nanoTime()-stressStarted > 30_000_000_000L && stressTicks>160) {
                        System.out.println("FIVE SECOND PASS: 30s real integrated session; queue peak "+peakQueue);
                        profile(client,new NetworkProfile(0,0,2,2,new BufferLimits(0,0,0,0)),false);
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

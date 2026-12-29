package com.agentkosticka;

import com.agentkosticka.mixin.ConnectionAccess;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Separate disposable-client probe for capture opt-out and stationary selected-slot history. */
public final class GhostCaptureRegression implements ClientModInitializer {
    private int tick, captures, captureCountAtDisable;
    private boolean started;
    private volatile int serverSlot = -1;
    private long delayedSelectionAt;
    private Position heldPosition;
    private static final Settings SETTINGS = PacketDelayClient.SETTINGS;

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::run); }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private static DelayHandler handler(Minecraft mc) {
        return ((ConnectionAccess)mc.getConnection().getConnection()).delayPackets$channel().pipeline().get(DelayHandler.class);
    }
    private static ItemStack hand(DelayHandler.Sent sent) {
        check(sent != null && sent.frame() instanceof PlayerRenderSnapshot, "missing captured avatar");
        return ((PlayerRenderSnapshot)sent.frame()).render(new AvatarRenderState()).rightHandItemStack;
    }
    private static void select(Minecraft mc, int slot) throws ReflectiveOperationException {
        mc.player.getInventory().setSelectedSlot(slot);
        var method = mc.gameMode.getClass().getDeclaredMethod("ensureHasSentCarriedItem");
        method.setAccessible(true);
        method.invoke(mc.gameMode);
    }
    private static void initialItem(Minecraft mc, Item expected) {
        check(hand(GhostFrames.initial(mc.player)).is(expected), "stale initial hotbar frame");
    }
    private static void hold(Minecraft mc, boolean enabled) {
        java.util.Arrays.stream(mc.options.keyMappings)
                .filter(key -> key.getName().equals("key.delaypackets.keybinding.hold.outgoing"))
                .findFirst().orElseThrow().setDown(enabled);
    }
    private void readServerSlot(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.execute(() -> serverSlot = server.getPlayerList().getPlayer(id).getInventory().getSelectedSlot());
    }
    private void run(Minecraft mc) {
        try {
            if (!started && ClientTestScreens.current(mc) instanceof TitleScreen && ClientTestScreens.ready(mc)) {
                started = true;
                SETTINGS.showClone = false; SETTINGS.showPending = false; SETTINGS.networkEnabled = false;
                GhostFrames.register(p -> { captures++; return PlayerRenderSnapshot.capture(p); });
                ClientTestWorld.open(mc);
                return;
            }
            if (mc.player == null || mc.level == null || ClientTestScreens.current(mc) != null) return;
            var player = mc.player;
            switch (++tick) {
                case 10, 12, 14, 16, 18, 20 -> player.setYRot(player.getYRot() + 2);
                case 25 -> {
                    check(captures == 0 && GhostFrames.initial(player).frame() == null && captures == 0,
                            "disabled player ghost extracted an avatar");
                    SETTINGS.showClone = true; SETTINGS.playerGhostOpacity = 0;
                    SETTINGS.networkEnabled = true; SETTINGS.outgoingDelayMs = 700;
                }
                case 30, 32, 34, 36, 38, 40 -> player.setYRot(player.getYRot() + 2);
                case 43 -> {
                    check(captures == 0 && handler(mc).sent() != null && handler(mc).sent().frame() == null,
                            "zero-opacity delayed player ghost extracted/retained an avatar");
                    SETTINGS.playerGhostOpacity = 50;
                }
                case 47 -> {
                    check(captures > 0 && handler(mc).sent().frame() instanceof PlayerRenderSnapshot,
                            "reenabling opacity failed to seed fresh avatar");
                    SETTINGS.outgoingDelayMs = 0;
                    var server = mc.getSingleplayerServer(); var pid = player.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(pid);
                        sp.getInventory().setItem(0, new ItemStack(Items.STICK));
                        sp.getInventory().setItem(1, new ItemStack(Items.DIAMOND));
                        sp.inventoryMenu.broadcastChanges();
                    });
                }
                case 60 -> { select(mc, 0); player.setYRot(player.getYRot() + 2); }
                case 65 -> {
                    initialItem(mc, Items.STICK);
                    select(mc, 1);
                    initialItem(mc, Items.DIAMOND);
                    hold(mc, true);
                }
                case 70 -> {
                    readServerSlot(mc);
                    check(hand(handler(mc).sent()).is(Items.DIAMOND), "immediate hold did not freeze selected diamond");
                    heldPosition = handler(mc).position();
                    SETTINGS.showClone = false;
                    captureCountAtDisable = captures;
                }
                case 72 -> { select(mc, 0); player.setYRot(player.getYRot() + 2); }
                case 75 -> {
                    check(serverSlot == 1, "server never received selected diamond before hold");
                    check(captures == captureCountAtDisable && handler(mc).sent().frame() == null,
                            "hold retained/captured hidden avatar");
                    check(heldPosition.equals(handler(mc).position()), "hidden hold lost previous sent position");
                    SETTINGS.showClone = true;
                }
                case 79 -> {
                    check(handler(mc).sent().frame() instanceof PlayerRenderSnapshot && captures > captureCountAtDisable,
                            "held avatar did not reseed after reenable");
                    check(heldPosition.equals(handler(mc).position()), "avatar reenable moved frozen position");
                    hold(mc, false);
                }
                case 88 -> { initialItem(mc, Items.STICK); readServerSlot(mc); SETTINGS.outgoingDelayMs = 1000; }
                case 93 -> {
                    check(hand(handler(mc).sent()).is(Items.STICK), "timed initial slot incorrect");
                    check(serverSlot == 0, "server never returned to selected stick");
                    select(mc, 1);
                    check(hand(handler(mc).sent()).is(Items.STICK), "selected-item frame advanced before delayed packet");
                    delayedSelectionAt = System.nanoTime();
                }
                default -> {
                    if (delayedSelectionAt == 0) return;
                    long elapsed = System.nanoTime() - delayedSelectionAt;
                    if (elapsed < 700_000_000L)
                        check(hand(handler(mc).sent()).is(Items.STICK), "delayed stationary slot changed prematurely");
                    if (elapsed > 1_600_000_000L) {
                        readServerSlot(mc);
                        check(hand(handler(mc).sent()).is(Items.DIAMOND), "timed stationary slot frame never released");
                        if (serverSlot != 1 && elapsed < 4_000_000_000L) return;
                        check(serverSlot == 1, "timed stationary slot did not reach server");
                        System.out.println("GHOST CAPTURE PASS: no extraction hidden/zero-alpha; fresh seed; immediate hold and 1s delayed selected-slot history");
                        mc.stop();
                    }
                }
            }
        } catch (Throwable ex) {
            ex.printStackTrace();
            System.out.println("GHOST CAPTURE FAIL: " + ex);
            mc.stop();
        }
    }
}

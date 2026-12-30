package com.agentkosticka;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Checks ordinary vanilla break/place prediction, received correction and acknowledgment in a local world. */
public final class BlockPredictionRegression implements ClientModInitializer {
    private static BlockPredictionRegression active;
    private static final class Seen {
        int localRed, localBlue, receivedRed, receivedBlue, alpha;
    }
    private final Map<BlockPos, Seen> samples = new HashMap<>();
    private boolean started;
    private int tick, conflictReceivedBeforePrediction;
    private long delayedActionAt;
    private volatile boolean delayedServerHeld, delayedServerDelivered;
    private volatile BlockPos outBreak, outPlace, inBreak, inPlace, rejected;
    private volatile boolean outboundHeldOnServer, inboundExecutedOnServer, correctionOnServer;

    @Override public void onInitializeClient() {
        active = this;
        ClientTickEvents.END_CLIENT_TICK.register(this::run);
    }

    public static void outline(BlockPos pos, int color, boolean local) {
        var test = active;
        if (test == null || color >>> 24 == 0) return;
        var s = test.samples.computeIfAbsent(pos.immutable(), p -> new Seen());
        s.alpha = color >>> 24;
        boolean red = (color >> 16 & 255) > (color & 255);
        if (local) { if (red) s.localRed++; else s.localBlue++; }
        else { if (red) s.receivedRed++; else s.receivedBlue++; }
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private Seen seen(BlockPos pos) { return samples.getOrDefault(pos, new Seen()); }
    private static void hold(Minecraft mc, String side, boolean enabled) {
        Arrays.stream(mc.options.keyMappings).filter(k -> k.getName().equals("key.delaypackets.keybinding.hold."+side))
                .findFirst().orElseThrow().setDown(enabled);
    }
    private static void place(Minecraft mc, BlockPos target) {
        BlockPos anchor = target.below();
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(anchor).add(0,.5,0),Direction.UP,anchor,false));
        check(mc.level.getBlockState(target).is(Blocks.STONE), "vanilla did not predict placement at " + target);
    }
    private static void breakBlock(Minecraft mc, BlockPos pos) {
        mc.gameMode.startDestroyBlock(pos,Direction.UP);
        check(mc.level.getBlockState(pos).isAir(), "vanilla did not predict breaking " + pos);
    }
    private static void prediction(Minecraft mc, BlockPos pos, boolean shouldBeAir) {
        var values = PendingBlockPrediction.snapshot(mc,true);
        var p = values.stream().filter(v->v.pos().equals(pos)).findFirst().orElseThrow(() -> new AssertionError("Missing native unacknowledged prediction: "+pos));
        check(p.verifiedState().isAir()!=shouldBeAir && p.predictedState().isAir()==shouldBeAir,
                "Invalid local prediction baseline at "+pos);
    }
    private static void noPrediction(Minecraft mc, BlockPos... positions) {
        var values = PendingBlockPrediction.snapshot(mc,true);
        for (var pos : positions) check(values.stream().noneMatch(v -> v.pos().equals(pos)), "Acknowledged prediction retained at "+pos);
    }
    private void run(Minecraft mc) {
        if (!started && ClientTestScreens.current(mc) instanceof TitleScreen && ClientTestScreens.ready(mc)) {
            started=true; ClientTestWorld.open(mc); return;
        }
        if(mc.level==null || mc.player==null || ClientTestScreens.current(mc)!=null) return;
        mc.player.setYRot(0); mc.player.setXRot(17);
        var server=mc.getSingleplayerServer(); var pid=mc.player.getUUID();
        switch (++tick) {
            case 15 -> server.execute(() -> {
                var sp=server.getPlayerList().getPlayer(pid);
                var level=sp.level();
                var origin=sp.blockPosition();
                outBreak=origin.offset(-1,0,3); outPlace=origin.offset(1,0,3);
                inBreak=origin.offset(-2,0,3); inPlace=origin.offset(2,0,3); rejected=origin.offset(0,0,3);
                for (BlockPos p: new BlockPos[]{outBreak,outPlace,inBreak,inPlace,rejected}) {
                    level.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(p,(p.equals(outBreak)||p.equals(inBreak)? Blocks.COBBLESTONE : Blocks.AIR).defaultBlockState());
                }
                sp.getInventory().setItem(0,new ItemStack(Items.STONE,64));
                sp.inventoryMenu.broadcastChanges();
            });
            case 31 -> {
                check(mc.level.getBlockState(outBreak).is(Blocks.COBBLESTONE) && mc.level.getBlockState(outPlace).isAir(), "Setup not received");
                check(mc.player.getMainHandItem().is(Items.STONE), "Setup hand not received");
                hold(mc,"outgoing",true);
            }
            case 36 -> { breakBlock(mc,outBreak); place(mc,outPlace); }
            case 42 -> {
                prediction(mc,outBreak,true); prediction(mc,outPlace,false);
                check(PendingBlockPrediction.snapshot(mc,false).isEmpty(), "Inactive prediction preview not suppressed");
                server.execute(() -> {
                    var level=server.getPlayerList().getPlayer(pid).level();
                    outboundHeldOnServer=level.getBlockState(outBreak).is(Blocks.COBBLESTONE) && level.getBlockState(outPlace).isAir();
                });
            }
            case 47 -> {
                check(outboundHeldOnServer, "outgoing hold changed actual server blocks");
                check(seen(outBreak).localRed>0 && seen(outPlace).localBlue>0, "outgoing held break/place local outline not drawn");
// @since 26.2
                net.minecraft.client.Screenshot.grab(mc,false);
// @else
//|                net.minecraft.client.Screenshot.grab(mc.gameDirectory,mc.getMainRenderTarget(),msg -> {});
// @end
                hold(mc,"outgoing",false);
            }
            case 65 -> {
                noPrediction(mc,outBreak,outPlace);
                check(mc.level.getBlockState(outBreak).isAir() && mc.level.getBlockState(outPlace).is(Blocks.STONE),"outgoing release did not reconcile");
                System.out.println("OUTBOUND PREDICTION PASS: actual vanilla break/place, red/blue local outlines, server unchanged until release and ack");
                hold(mc,"incoming",true);
            }
            case 70 -> server.execute(() -> {
                var level=server.getPlayerList().getPlayer(pid).level();
                level.setBlockAndUpdate(rejected,Blocks.DIAMOND_BLOCK.defaultBlockState());
            });
            case 76 -> {
                check(mc.level.getBlockState(rejected).isAir(),"held conflicting server update applied before action");
                conflictReceivedBeforePrediction=seen(rejected).receivedBlue;
                breakBlock(mc,inBreak); place(mc,inPlace); place(mc,rejected);
            }
            case 82 -> {
                prediction(mc,inBreak,true); prediction(mc,inPlace,false); prediction(mc,rejected,false);
                server.execute(() -> {
                    var level=server.getPlayerList().getPlayer(pid).level();
                    inboundExecutedOnServer=level.getBlockState(inBreak).isAir() && level.getBlockState(inPlace).is(Blocks.STONE);
                    correctionOnServer=level.getBlockState(rejected).is(Blocks.DIAMOND_BLOCK);
                });
            }
            case 88 -> {
                check(inboundExecutedOnServer,"inbound hold did not break/place on actual server");
                check(correctionOnServer,"server conflict was not preserved");
                System.out.println("INBOUND SAMPLES break="+seen(inBreak).receivedRed+"/"+seen(inBreak).localRed
                        +"; place="+seen(inPlace).receivedBlue+"/"+seen(inPlace).localBlue
                        +"; correction="+seen(rejected).receivedBlue+"/"+seen(rejected).localBlue);
                check(seen(inBreak).receivedRed>0 && seen(inPlace).receivedBlue>0,"same predicted and received state lost red/blue outlines");
                check(seen(rejected).receivedBlue>conflictReceivedBeforePrediction && seen(rejected).localBlue==0,"received contradiction did not take priority");
                check(mc.level.getBlockState(rejected).is(Blocks.STONE),"correction mutated client world before receipt release");
// @since 26.2
                net.minecraft.client.Screenshot.grab(mc,false);
// @else
//|                net.minecraft.client.Screenshot.grab(mc.gameDirectory,mc.getMainRenderTarget(),msg -> {});
// @end
                var settings=PacketDelayClient.SETTINGS;
                settings.serverBlockGeometryOpacity=40; settings.showServerBlockGeometry=true;
                settings.serverBlockOutlinesOpacity=65; settings.showServerBlockOutlines=false;
                samples.clear(); PendingGhostProbe.reset();
            }
            case 95 -> {
                check(PendingGhostProbe.blockAt(rejected,"block/diamond_block",102),"geometry-only correction did not render textured diamond at 40%");
                check(samples.isEmpty(),"outline-disabled category still submitted outlines");
                var settings=PacketDelayClient.SETTINGS;
                settings.showServerBlockGeometry=false; settings.showServerBlockOutlines=true;
                samples.clear(); PendingGhostProbe.reset();
            }
            case 102 -> {
                check(!PendingGhostProbe.blockSubmitted(rejected),"geometry-disabled category still submitted model");
                check(seen(rejected).receivedBlue>0 && seen(rejected).alpha==166,"outline-only correction did not render at 65%");
                System.out.println("BLOCK CATEGORY PASS: geometry-only diamond 102, outline-only blue 166, switches independent");
                var settings=PacketDelayClient.SETTINGS;
                settings.showServerBlockGeometry=true; settings.showServerBlockOutlines=true;
                hold(mc,"incoming",false);
            }
            case 122 -> {
                noPrediction(mc,inBreak,inPlace,rejected);
                check(mc.level.getBlockState(inBreak).isAir() && mc.level.getBlockState(inPlace).is(Blocks.STONE)
                        && mc.level.getBlockState(rejected).is(Blocks.DIAMOND_BLOCK),"inbound release did not apply authoritative correction and ack");
                System.out.println("INBOUND PREDICTION PASS: received confirmation vs local prediction, corrected prediction and ack");
                samples.clear();
                PacketDelayClient.SETTINGS.networkEnabled=true;
                PacketDelayClient.SETTINGS.outgoingDelayMs=1000;
                PacketDelayClient.SETTINGS.incomingDelayMs=700;
            }
            case 129 -> {
                delayedActionAt=System.nanoTime();
                breakBlock(mc,outPlace); place(mc,outBreak);
                server.execute(() -> {
                    var level=server.getPlayerList().getPlayer(pid).level();
                    delayedServerHeld=level.getBlockState(outPlace).is(Blocks.STONE) && level.getBlockState(outBreak).isAir();
                });
            }
            case 133 -> {
                check(System.nanoTime()-delayedActionAt<1_000_000_000L, "client too slow to sample pre-release timed prediction");
                check(delayedServerHeld, "custom outgoing delay did not retain both interactions");
                prediction(mc,outPlace,true); prediction(mc,outBreak,false);
                check(seen(outPlace).localRed>0 && seen(outBreak).localBlue>0, "custom delay omitted local red/blue outlines");
            }
            default -> {
                if (delayedActionAt==0 || System.nanoTime()-delayedActionAt<2_600_000_000L) return;
                if (!delayedServerDelivered) {
                    server.execute(() -> {
                        var level=server.getPlayerList().getPlayer(pid).level();
                        delayedServerDelivered=level.getBlockState(outPlace).isAir() && level.getBlockState(outBreak).is(Blocks.STONE);
                    });
                    check(System.nanoTime()-delayedActionAt<7_000_000_000L,"timed delayed server interactions never delivered");
                    return;
                }
                check(seen(outPlace).receivedRed>0 && seen(outBreak).receivedBlue>0,"timed inbound confirmation outlines not submitted");
                noPrediction(mc,outPlace,outBreak);
                check(mc.level.getBlockState(outPlace).isAir() && mc.level.getBlockState(outBreak).is(Blocks.STONE),"timed acknowledgment did not converge");
                PacketDelayClient.SETTINGS.outgoingDelayMs=0; PacketDelayClient.SETTINGS.incomingDelayMs=0;
                System.out.println("BLOCK PREDICTION PASS: outgoing/incoming hold placement and breaking, correction and ack, 1000ms outgoing/700ms incoming timed prediction/replay");
                active=null; mc.stop();
            }
        }
    }
}

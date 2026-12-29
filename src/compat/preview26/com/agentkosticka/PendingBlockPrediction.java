package com.agentkosticka;

import com.agentkosticka.mixin.ClientPredictionAccess;
import com.agentkosticka.mixin.PredictionMapAccess;
import com.agentkosticka.mixin.VerifiedBlockAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** A read-only view of vanilla's local, still-unacknowledged block predictions.
 * These are guesses made by the client, not authoritative server changes. */
public final class PendingBlockPrediction {
    private PendingBlockPrediction() {}
    public record Prediction(BlockPos pos, BlockState verifiedState, BlockState predictedState, int sequence) {}
    private static final int MAX_INSPECTED = 256;

    public static List<Prediction> snapshot(Minecraft mc, boolean active) {
        var server = mc.getSingleplayerServer();
        var level = mc.level;
        if (!active || server == null || server.isPublished() || level == null || mc.player == null) return List.of();
        var handler = ((ClientPredictionAccess)level).delayPackets$predictionHandler();
        var map = ((PredictionMapAccess)handler).delayPackets$verifiedStates();
        if (map.isEmpty()) return List.of();
        var items = new ArrayList<Prediction>(Math.min(map.size(), MAX_INSPECTED));
        var entries = map.long2ObjectEntrySet().iterator();
        for (int i=0; i<MAX_INSPECTED && entries.hasNext(); i++) {
            var entry = entries.next();
            var pos = BlockPos.of(entry.getLongKey());
            if (!level.hasChunkAt(pos) || Vec3.atCenterOf(pos).distanceToSqr(mc.player.position()) > 48*48) continue;
            var baseline = (VerifiedBlockAccess)entry.getValue();
            var known = baseline.delayPackets$blockState();
            var predicted = level.getBlockState(pos);
            if (known != predicted) items.add(new Prediction(pos, known, predicted, baseline.delayPackets$sequence()));
        }
        // No cache: acknowledgments and world transitions are represented by vanilla's own state.
        return List.copyOf(items);
    }

    /** Caller already checked loaded chunk/frustum/LOS and local-only diagnostic controls. */
    public static void outline(BlockPos pos, int color, boolean localPrediction) {
        if ((color >>> 24) == 0) return;
        Gizmos.cuboid(new AABB(pos).inflate(0.012), GizmoStyle.stroke(color, 1));
        if (localPrediction) Gizmos.billboardText(Component.translatable("delaypackets.ghost.local_prediction").getString(),
                Vec3.atLowerCornerWithOffset(pos, .5, 1.15, .5),
                TextGizmo.Style.forColorAndCentered(color).withScale(.25f));
    }
}

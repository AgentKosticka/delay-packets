package com.agentkosticka;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Extract baked block geometry without installing blocks in the live ClientLevel. */
public final class PendingBlocks {
    private record Shape(BlockPos pos, List<BlockStateModelPart> parts, int[] tints, Identifier atlas, int light, int alpha) {}
    private static final Map<LevelRenderState, List<Shape>> frames = Collections.synchronizedMap(new WeakHashMap<>());

    private PendingBlocks() {}

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            List<Shape> shapes = frames.remove(context.levelState());
            if (shapes == null || !PendingView.allowed(Minecraft.getInstance())) return;
            var eye = context.levelState().cameraRenderState.pos;
            for (Shape shape : shapes) submit(shape.pos, shape.parts, shape.tints, shape.atlas, shape.light, shape.alpha, eye, context.poseStack(), context.submitNodeCollector());
        });
    }

    private static void submit(BlockPos pos, List<BlockStateModelPart> parts, int[] tints, Identifier atlas, int light, int alpha,
                               Vec3 eye, PoseStack pose, SubmitNodeCollector collector) {
        pose.pushPose();
        // Expansion keeps a replacement preview visible alongside the still-present block.
        pose.translate(pos.getX() - eye.x + .5, pos.getY() - eye.y + .5, pos.getZ() - eye.z + .5);
        pose.scale(1.012f, 1.012f, 1.012f);
        pose.translate(-.5, -.5, -.5);
        new GhostLayerCollector(collector, alpha).submitBlockModel(pose, RenderTypes.entityTranslucent(atlas),
                parts, tints, light, OverlayTexture.NO_OVERLAY, EntityRenderState.NO_OUTLINE);
        pose.popPose();
    }

    public static void clear() { frames.clear(); }

    public static void reset(LevelRenderState state) { frames.remove(state); }

    public static boolean extract(Minecraft mc, LevelRenderState frame, BlockPos pos, BlockState block, int alpha) {
        if (block.isAir() || block.getRenderShape() != RenderShape.MODEL) return false;
        var model = mc.getModelManager().getBlockStateModelSet().get(block);
        if (model == null) return false;
        var parts = new ArrayList<BlockStateModelPart>();
        model.collectParts(RandomSource.create(block.getSeed(pos)), parts);
        Identifier atlas = null;
        int count = 0, highestTintIndex = -1;
        for (var part : parts) {
            var quads = new ArrayList<BakedQuad>(part.getQuads(null));
            for (Direction side : Direction.values()) quads.addAll(part.getQuads(side));
            for (BakedQuad quad : quads) {
                if (++count > 2048) return false;
                highestTintIndex = Math.max(highestTintIndex, quad.materialInfo().tintIndex());
                atlas = quad.materialInfo().sprite().atlasLocation();
            }
        }
        if (count == 0 || highestTintIndex > 128) return false;
        int[] tints = new int[highestTintIndex+1];
        for (int i=0; i<tints.length; i++) {
            var source = mc.getBlockColors().getTintSource(block, i);
            tints[i] = source == null ? 0xffffff : source.colorInWorld(block, mc.level, pos);
        }
// @since 26.2
        int light = LightCoordsUtil.getLightCoords(mc.level, pos);
// @else
//|        int light = net.minecraft.client.renderer.LevelRenderer.getLightCoords(mc.level, pos);
// @end
        frames.computeIfAbsent(frame, ignored -> new ArrayList<>()).add(
                new Shape(pos.immutable(), List.copyOf(parts), tints, atlas, light, alpha));
        return true;
    }
}

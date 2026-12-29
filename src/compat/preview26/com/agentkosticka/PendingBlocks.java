package com.agentkosticka;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Extract baked block geometry without installing blocks in the live ClientLevel. */
public final class PendingBlocks {
    private record Face(BakedQuad quad, int color, int light) {}
    private record Shape(BlockPos pos, Map<Identifier, List<Face>> atlases) {}
    private static final Map<LevelRenderState, List<Shape>> frames = Collections.synchronizedMap(new WeakHashMap<>());

    private PendingBlocks() {}

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            List<Shape> shapes = frames.remove(context.levelState());
            if (shapes == null || !PendingView.allowed(Minecraft.getInstance())) return;
            var eye = context.levelState().cameraRenderState.pos;
            var pose = context.poseStack();
            for (Shape shape : shapes) {
                pose.pushPose();
                pose.translate(shape.pos.getX() - eye.x + .5, shape.pos.getY() - eye.y + .5, shape.pos.getZ() - eye.z + .5);
                pose.scale(1.004f, 1.004f, 1.004f);
                pose.translate(-.5, -.5, -.5);
                for (var atlas : shape.atlases.entrySet()) {
                    List<Face> faces = atlas.getValue();
                    context.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityTranslucent(atlas.getKey()), (transform, vertices) -> {
                        var instance = new QuadInstance();
                        for (Face face : faces) {
                            instance.setColor(face.color);
                            instance.setLightCoords(face.light);
                            vertices.putBakedQuad(transform, face.quad, instance);
                        }
                    });
                }
                pose.popPose();
            }
        });
    }

    public static void reset(LevelRenderState state) { frames.remove(state); }

    public static boolean extract(Minecraft mc, LevelRenderState frame, BlockPos pos, BlockState block, int alpha) {
        if (block.isAir() || block.getRenderShape() != RenderShape.MODEL) return false;
        var model = mc.getModelManager().getBlockStateModelSet().get(block);
        if (model == null) return false;
        var parts = new ArrayList<BlockStateModelPart>();
        model.collectParts(RandomSource.create(block.getSeed(pos)), parts);
        Map<Identifier,List<Face>> faces = new LinkedHashMap<>();
        int count = 0;
        for (var part : parts) {
            var quads = new ArrayList<>(part.getQuads(null));
            for (Direction side : Direction.values()) quads.addAll(part.getQuads(side));
            for (BakedQuad quad : quads) {
                if (++count > 2048) return false;
                int tint = 0xffffff;
                if (quad.materialInfo().isTinted()) {
                    var source = mc.getBlockColors().getTintSource(block, quad.materialInfo().tintIndex());
                    if (source != null) tint = source.colorInWorld(block, mc.level, pos);
                }
                int light = LightCoordsUtil.getLightCoords(mc.level, pos.relative(quad.direction()));
                Identifier atlas = quad.materialInfo().sprite().atlasLocation();
                faces.computeIfAbsent(atlas, ignored -> new ArrayList<>()).add(
                        new Face(quad, GhostAppearance.tint(tint, alpha), light));
            }
        }
        if (count == 0) return false;
        frames.computeIfAbsent(frame, ignored -> new ArrayList<>()).add(new Shape(pos,faces));
        return true;
    }
}

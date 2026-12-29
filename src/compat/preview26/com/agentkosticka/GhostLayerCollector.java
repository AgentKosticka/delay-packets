package com.agentkosticka;

import com.agentkosticka.mixin.GhostRenderTypeAccess;
import com.agentkosticka.mixin.GhostRenderSetupAccess;
import com.agentkosticka.mixin.GhostTextureBindingAccess;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Vanilla layers may submit their own models, block/item quads, or unrelated effects.
 * Keep textured geometry; send it through a depth-tested translucent pass instead of
 * letting a layer use an opaque, additive, outline or see-through pass.
 */
public final class GhostLayerCollector implements SubmitNodeCollector {
    private record Face(BakedQuad quad, int tint) {}
    private final OrderedSubmitNodeCollector delegate;
    private final int alpha;

    public GhostLayerCollector(OrderedSubmitNodeCollector delegate, int alpha) {
        this.delegate = delegate;
        this.alpha = alpha;
    }

    @Override public OrderedSubmitNodeCollector order(int order) {
        return delegate instanceof SubmitNodeCollector root
                ? new GhostLayerCollector(root.order(order), alpha) : this;
    }

    private static Identifier texture(RenderType type) {
        if (type == null || type.isOutline()) return null;
        var setup = ((GhostRenderTypeAccess) type).delayPackets$state();
        var textures = ((GhostRenderSetupAccess)(Object)setup).delayPackets$textures();
        Object binding = textures.get("Sampler0");
        if (!(binding instanceof GhostTextureBindingAccess texture)) return null;
        Identifier id = texture.delayPackets$texture();
        // Glint is an extra effect, not the underlying equipment texture.
        return id.getPath().contains("enchanted_glint") ? null : id;
    }

    @Override public <S> void submitModel(Model<? super S> model, S state, PoseStack poses, RenderType type,
                                           int light, int overlay, int color, UvMapping uv, int outline) {
        Identifier id = texture(type);
        if (id == null) return;
        int opacity = ((color >>> 24) * alpha + 127) / 255;
        if (opacity == 0) return;
        delegate.submitModel(model, state, poses, RenderTypes.entityTranslucent(id),
                light, overlay, GhostAppearance.tint(color, opacity), uv, EntityRenderState.NO_OUTLINE);
    }

    @Override public void submitBlockModel(PoseStack poses, RenderType type,
                                            List<BlockStateModelPart> parts, int[] tints, int light, int overlay, int outline) {
        var quads = new ArrayList<BakedQuad>();
        for (var part : parts) {
            quads.addAll(part.getQuads(null));
            for (Direction side : Direction.values()) quads.addAll(part.getQuads(side));
        }
        // Keep block-shaped layers in the native block-model feature phase. Custom
        // geometry is drawn separately and can be obscured by the base mob's model.
        var atlases = new LinkedHashMap<Identifier, List<BakedQuad>>();
        var colors = new java.util.ArrayList<Integer>();
        var indices = new LinkedHashMap<Integer, Integer>();
        for (var quad : quads) {
            var material = quad.materialInfo();
            int oldIndex = material.tintIndex();
            int rgb = tints != null && oldIndex >= 0 && oldIndex < tints.length ? tints[oldIndex] : 0xffffff;
            int color = GhostAppearance.tint(rgb, alpha);
            int index = indices.computeIfAbsent(color, key -> { colors.add(key); return colors.size() - 1; });
            BakedQuad.MaterialInfo tinted = new BakedQuad.MaterialInfo(material.sprite(), material.layer(),
                    material.itemRenderType(), material.itemGlintRenderType(), material.itemGlintSpecialRenderType(),
                    index, material.shadeDirectionOverride(), material.lightEmission());
            BakedQuad tintedQuad = new BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
                    quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), quad.direction(), tinted);
            atlases.computeIfAbsent(material.sprite().atlasLocation(), ignored -> new ArrayList<>()).add(tintedQuad);
        }
        int[] tintLayers = colors.stream().mapToInt(Integer::intValue).toArray();
        for (var atlas : atlases.entrySet()) {
            var faces = atlas.getValue();
            BlockStateModelPart tintedPart = new BlockStateModelPart() {
                @Override public List<BakedQuad> getQuads(Direction side) { return side == null ? faces : List.of(); }
                @Override public boolean useAmbientOcclusion() { return false; }
                @Override public net.minecraft.client.resources.model.sprite.Material.Baked particleMaterial() { return parts.getFirst().particleMaterial(); }
                @Override public int materialFlags() { return 0; }
            };
            delegate.submitBlockModel(poses, RenderTypes.entityTranslucent(atlas.getKey()), List.of(tintedPart),
                    tintLayers, light, overlay, EntityRenderState.NO_OUTLINE);
        }
    }

    @Override public void submitItem(PoseStack poses, ItemDisplayContext context, int light, int overlay,
                                     int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
        submitFaces(poses, quads.all(), tints, light, overlay);
    }

    private void submitFaces(PoseStack poses, List<BakedQuad> quads, int[] tints, int light, int overlay) {
        var atlases = new LinkedHashMap<Identifier, List<Face>>();
        for (BakedQuad quad : quads) {
            int index = quad.materialInfo().tintIndex();
            int rgb = tints != null && index >= 0 && index < tints.length ? tints[index] : 0xffffff;
            atlases.computeIfAbsent(quad.materialInfo().sprite().atlasLocation(), ignored -> new ArrayList<>())
                    .add(new Face(quad, GhostAppearance.tint(rgb, alpha)));
        }
        for (var atlas : atlases.entrySet()) {
            List<Face> faces = atlas.getValue();
            delegate.submitCustomGeometry(poses, RenderTypes.entityTranslucent(atlas.getKey()), (pose, vertices) -> {
                var instance = new QuadInstance();
                instance.setLightCoords(light);
                instance.setOverlayCoords(overlay);
                for (Face face : faces) {
                    instance.setColor(face.tint);
                    vertices.putBakedQuad(pose, face.quad, instance);
                }
            });
        }
    }

    // Unsupported effect submissions must not accidentally become opaque or see-through ghosts.
    @Override public void submitShadow(PoseStack poses, float radius, List<EntityRenderState.ShadowPiece> pieces) {}
    @Override public void submitNameTag(PoseStack poses, Vec3 pos, int y, Component text, boolean discrete, int light, CameraRenderState camera) {}
    @Override public void submitText(PoseStack poses, float x, float y, FormattedCharSequence text, boolean shadow, Font.DisplayMode mode, int color, int background, int light, int outline) {}
    @Override public void submitTextBackground(PoseStack poses, float x1, float y1, float x2, float y2, int color, Font.DisplayMode mode, int light) {}
    @Override public void submitFlame(PoseStack poses, EntityRenderState state, Quaternionf rotation) {}
    @Override public void submitLeash(PoseStack poses, EntityRenderState.LeashState state) {}
    @Override public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack poses, RenderType type, int light, int overlay, int color, ModelFeatureRenderer.CrumblingOverlay crumbling) {}
    @Override public void submitMovingBlock(PoseStack poses, MovingBlockRenderState state, int outline) {}
    @Override public void submitBreakingBlockModel(PoseStack poses, List<BlockStateModelPart> parts, int progress, boolean outline) {}
    @Override public void submitShapeOutline(PoseStack poses, VoxelShape shape, RenderType type, int color, float width, boolean outline) {}
    @Override public void submitCustomGeometry(PoseStack poses, RenderType type, CustomGeometryRenderer renderer) {}
    @Override public void submitQuadParticleGroup(QuadParticleRenderState particles) {}
    @Override public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group gizmos, CameraRenderState camera, boolean top) {}
}

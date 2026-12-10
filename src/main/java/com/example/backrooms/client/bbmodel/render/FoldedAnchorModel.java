package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.Backrooms;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.client.bbmodel.RealityAnchorVisuals;
import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.model.BBModel.Bone;
import com.example.backrooms.client.bbmodel.model.BBModel.Vertex;
import com.example.backrooms.client.bbmodel.model.BBModelParser;
import com.google.gson.JsonParseException;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Transformation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.IModelBuilder;
import net.minecraftforge.client.model.geometry.IGeometryBakingContext;
import net.minecraftforge.client.model.geometry.IGeometryLoader;
import net.minecraftforge.client.model.geometry.SimpleUnbakedGeometry;
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class FoldedAnchorModel extends SimpleUnbakedGeometry<FoldedAnchorModel> {
    private final BBModel model;

    FoldedAnchorModel(BBModel model) {
        this.model = model;
    }

    @SubscribeEvent
    public static void register(ModelEvent.RegisterGeometryLoaders event) {
        IGeometryLoader<FoldedAnchorModel> loader = (json, context) -> {
            var resources = Minecraft.getInstance().getResourceManager();
            try (var reader = resources.openAsReader(RealityAnchorVisuals.MODEL)) {
                return new FoldedAnchorModel(BBModelParser.parse(reader));
            } catch (IOException ex) {
                throw new JsonParseException("Could not read " + RealityAnchorVisuals.MODEL, ex);
            }
        };
        event.register("folded_anchor", loader);
    }

    @Override
    protected void addQuads(IGeometryBakingContext owner, IModelBuilder<?> builder, ModelBaker baker,
                            Function<Material, TextureAtlasSprite> spriteGetter, ModelState state, ResourceLocation location) {
        List<TextureAtlasSprite> sprites = IntStream.range(0, model.textures().size())
                .mapToObj(index -> spriteGetter.apply(owner.getMaterial(Integer.toString(index))))
                .toList();
        bakePose(state.getRotation().compose(owner.getRootTransform()), sprites::get,
                owner.useAmbientOcclusion(), builder::addUnculledFace);
    }

    void bakePose(Transformation transform, Function<Integer, TextureAtlasSprite> sprites,
                  boolean ambientOcclusion, Consumer<BakedQuad> output) {
        var animator = new BBAnimator();
        var retract = model.clips().get(RealityAnchorBlockEntity.RETRACT);
        if (retract == null) throw new IllegalStateException("Reality Anchor model has no retract clip");
        animator.controller("folded").seek(retract, 0, retract.length());
        animator.update(0, null);
        var poses = new PoseStack();
        poses.translate(0.5F, 0, 0.5F);
        var consumer = new QuadBakingVertexConsumer(output);
        consumer.setTintIndex(-1);
        consumer.setShade(true);
        consumer.setHasAmbientOcclusion(ambientOcclusion);
        bakeBones(model.roots(), animator, RealityAnchorVisuals.foldedControls(), poses,
                transform.blockCenterToCorner(), sprites, consumer, new Quaternionf());
    }

    private static void bakeBones(List<Bone> bones, BBAnimator animator, BBAnimator.BoneOverride controls,
                                  PoseStack poses, Transformation transform, Function<Integer, TextureAtlasSprite> sprites,
                                  QuadBakingVertexConsumer consumer, Quaternionf rotation) {
        for (Bone bone : bones) {
            poses.pushPose();
            if (BBModelRenderer.applyBone(bone, animator, controls, null, poses, rotation)) {
                var positionMatrix = new Matrix4f(transform.getMatrix()).mul(poses.last().pose());
                var normalMatrix = new Matrix3f(transform.getNormalMatrix()).mul(poses.last().normal());
                var position = new Vector3f();
                var normal = new Vector3f();
                for (var face : bone.quads()) {
                    var n = face.normal();
                    normalMatrix.transform(normal.set(n.x(), n.y(), n.z())).normalize();
                    var sprite = sprites.apply(face.texture());
                    consumer.setSprite(sprite);
                    consumer.setDirection(Direction.getNearest(normal.x(), normal.y(), normal.z()));
                    vertex(face.a(), positionMatrix, position, normal, sprite, consumer);
                    vertex(face.b(), positionMatrix, position, normal, sprite, consumer);
                    vertex(face.c(), positionMatrix, position, normal, sprite, consumer);
                    vertex(face.d(), positionMatrix, position, normal, sprite, consumer);
                }
                bakeBones(bone.children(), animator, controls, poses, transform, sprites, consumer, rotation);
            }
            poses.popPose();
        }
    }

    private static void vertex(Vertex vertex, Matrix4f matrix, Vector3f position, Vector3f normal,
                               TextureAtlasSprite sprite, QuadBakingVertexConsumer consumer) {
        matrix.transformPosition(position.set(vertex.x(), vertex.y(), vertex.z()));
        consumer.vertex(position.x(), position.y(), position.z()).color(255, 255, 255, 255)
                .uv(sprite.getU(vertex.u() * 16), sprite.getV(vertex.v() * 16))
                .normal(normal.x(), normal.y(), normal.z()).endVertex();
    }
}

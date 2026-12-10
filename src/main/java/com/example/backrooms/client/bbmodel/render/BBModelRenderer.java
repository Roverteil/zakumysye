package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.animation.BBAnimator.BoneOverride;
import com.example.backrooms.client.bbmodel.animation.BBAnimator.Pose;
import com.example.backrooms.client.bbmodel.model.BBModel.Bone;
import com.example.backrooms.client.bbmodel.model.BBModel.Quad;
import com.example.backrooms.client.bbmodel.model.BBModel.Vertex;
import com.example.backrooms.client.bbmodel.render.BBGeometry.BakedBone;
import com.example.backrooms.client.bbmodel.render.BBGeometry.Surface;
import com.example.backrooms.client.bbmodel.render.BBModelResources.Loaded;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class BBModelRenderer {
    private static final Vec ZERO = new Vec(0, 0, 0);

    private BBModelRenderer() {}

    @FunctionalInterface
    public interface BoneTransform {
        /** Apply a parent-local transform; return true to replace the bone's authored pivot and rest rotation. */
        boolean apply(Bone bone, PoseStack poses);
    }

    public static void render(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                              PoseStack poses, MultiBufferSource buffers, int light, int overlay, List<BBRenderLayer> layers) {
        render(model, animator, overrides, poses, buffers, light, overlay, layers, null);
    }

    public static void render(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                              PoseStack poses, MultiBufferSource buffers, int light, int overlay, List<BBRenderLayer> layers,
                              @Nullable BoneTransform boneTransform) {
        draw(model, animator, overrides, poses, buffers, null, light, overlay, 1, 1, 1, 1, false, boneTransform);
        if (!layers.isEmpty()) {
            LayerContext context = new LayerContext(model, animator, overrides, poses, buffers, light, overlay, boneTransform);
            for (int i = 0; i < layers.size(); i++) layers.get(i).render(context);
        }
    }

    public static void renderTo(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                                PoseStack poses, VertexConsumer consumer, int light, int overlay,
                                float red, float green, float blue, float alpha) {
        renderTo(model, animator, overrides, poses, consumer, light, overlay, red, green, blue, alpha, null);
    }

    public static void renderTo(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                                PoseStack poses, VertexConsumer consumer, int light, int overlay,
                                float red, float green, float blue, float alpha, @Nullable BoneTransform boneTransform) {
        renderTo(model, animator, overrides, poses, consumer, light, overlay, red, green, blue, alpha, boneTransform, null);
    }

    public static void renderTo(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                                PoseStack poses, VertexConsumer consumer, int light, int overlay,
                                float red, float green, float blue, float alpha, @Nullable BoneTransform boneTransform,
                                @Nullable ResourceLocation atlas) {
        draw(model, animator, overrides, poses, null, consumer, light, overlay, red, green, blue, alpha, false,
                boneTransform, atlas);
    }

    public static void renderEmissiveTo(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                                        PoseStack poses, VertexConsumer consumer, int overlay,
                                        float red, float green, float blue, float alpha) {
        renderEmissiveTo(model, animator, overrides, poses, consumer, overlay, red, green, blue, alpha, null);
    }

    public static void renderEmissiveTo(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                                        PoseStack poses, VertexConsumer consumer, int overlay,
                                        float red, float green, float blue, float alpha, @Nullable BoneTransform boneTransform) {
        draw(model, animator, overrides, poses, null, consumer, LightTexture.FULL_BRIGHT, overlay,
                red, green, blue, alpha, true, boneTransform);
    }

    public static void renderEmissive(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                                      PoseStack poses, MultiBufferSource buffers, int overlay,
                                      float red, float green, float blue, float alpha, @Nullable BoneTransform boneTransform) {
        draw(model, animator, overrides, poses, buffers, null, LightTexture.FULL_BRIGHT, overlay,
                red, green, blue, alpha, true, boneTransform);
    }

    public record LayerContext(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                               PoseStack poses, MultiBufferSource buffers, int light, int overlay,
                               @Nullable BoneTransform boneTransform) {
        public void renderEmissive(float red, float green, float blue, float alpha) {
            BBModelRenderer.renderEmissive(model, animator, overrides, poses, buffers, overlay,
                    red, green, blue, alpha, boneTransform);
        }

        public boolean atBone(String bone, Consumer<PoseStack> action) {
            List<Bone> path = model.geometry().bonePaths().get(bone);
            if (path == null) return false;
            BBAnimator poseSource = poseSource(animator, overrides);
            Quaternionf rotation = new Quaternionf();
            poses.pushPose();
            try {
                for (int i = 0; i < path.size(); i++) {
                    if (!applyBone(path.get(i), poseSource, overrides, boneTransform, poses, rotation)) return false;
                }
                action.accept(poses);
                return true;
            } finally {
                poses.popPose();
            }
        }
    }

    private static void draw(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                             PoseStack poses, @Nullable MultiBufferSource buffers, @Nullable VertexConsumer direct,
                             int light, int overlay, float red, float green, float blue, float alpha, boolean emissive,
                             @Nullable BoneTransform boneTransform) {
        draw(model, animator, overrides, poses, buffers, direct, light, overlay, red, green, blue, alpha, emissive,
                boneTransform, null);
    }

    private static void draw(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                             PoseStack poses, @Nullable MultiBufferSource buffers, @Nullable VertexConsumer direct,
                             int light, int overlay, float red, float green, float blue, float alpha, boolean emissive,
                             @Nullable BoneTransform boneTransform, @Nullable ResourceLocation atlas) {
        if (!(alpha > 0) || model.geometry().roots().isEmpty()) return;
        Draw pass = new Draw(model, poseSource(animator, overrides), overrides, poses, buffers, direct,
                light, overlay, red, green, blue, alpha, emissive, boneTransform, atlas);
        pass.bones(model.geometry().roots());
        pass.flush();
    }

    @Nullable
    private static BBAnimator poseSource(@Nullable BBAnimator animator, @Nullable BoneOverride overrides) {
        return animator != null || overrides == null ? animator : new BBAnimator();
    }

    private static boolean applyBone(Bone bone, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                                     @Nullable BoneTransform boneTransform, PoseStack poses, Quaternionf rotation) {
        Pose animated = animator == null ? null : animator.pose(bone.name(), overrides);
        if (animated != null && !animated.visible()) return false;

        Vec position = animated == null ? ZERO : animated.position();
        Vec angles = animated == null ? ZERO : animated.rotation();
        Vec scale = animated == null ? null : animated.scale();
        boolean replaced = boneTransform != null && boneTransform.apply(bone, poses);
        Vec pivot = replaced ? ZERO : bone.pivot();
        float px = pivot.x() + position.x();
        float py = pivot.y() + position.y();
        float pz = pivot.z() + position.z();
        if (px != 0 || py != 0 || pz != 0) poses.translate(px, py, pz);

        Vec rest = replaced ? ZERO : bone.rotation();
        float x = rest.x() + angles.x();
        float y = rest.y() + angles.y();
        float z = rest.z() + angles.z();
        if (x != 0 || y != 0 || z != 0) poses.mulPose(rotation.rotationZYX(z, y, x));
        if (scale != null) scale(poses, scale);
        return true;
    }

    static void scale(PoseStack poses, Vec scale) {
        float x = scale.x();
        float y = scale.y();
        float z = scale.z();
        if (x != 1 || y != 1 || z != 1) {
            PoseStack.Pose pose = poses.last();
            pose.pose().scale(x, y, z);
            // Use an inverse-transpose scale; collapsed axes must not poison the normal matrix.
            if (x != y || y != z || x < 0) {
                pose.normal().scale(inverseScale(x), inverseScale(y), inverseScale(z));
            }
        }
    }

    private static float inverseScale(float scale) {
        return 1 / Math.copySign(Math.max(Math.abs(scale), 1.0E-6F), scale);
    }

    private static final class Draw {
        private final Loaded model;
        private final BBAnimator animator;
        private final BoneOverride overrides;
        private final PoseStack poses;
        private final MultiBufferSource buffers;
        private final VertexConsumer direct;
        private final int light;
        private final int overlay;
        private final float red, green, blue, alpha;
        private final boolean emissive;
        private final BoneTransform boneTransform;
        private final ResourceLocation atlas;
        private final Quaternionf rotation = new Quaternionf();
        private final Vector3f normal = new Vector3f();
        private final Vector3f position = new Vector3f();
        private final Map<RenderType, List<Batch>> batches;

        private Draw(Loaded model, @Nullable BBAnimator animator, @Nullable BoneOverride overrides,
                     PoseStack poses, @Nullable MultiBufferSource buffers, @Nullable VertexConsumer direct,
                     int light, int overlay, float red, float green, float blue, float alpha, boolean emissive,
                     @Nullable BoneTransform boneTransform, @Nullable ResourceLocation atlas) {
            this.model = model;
            this.animator = animator;
            this.overrides = overrides;
            this.poses = poses;
            this.buffers = buffers;
            this.direct = direct;
            this.light = light;
            this.overlay = overlay;
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
            this.emissive = emissive;
            this.boneTransform = boneTransform;
            this.atlas = atlas;
            this.batches = direct == null ? new LinkedHashMap<>() : Map.of();
        }

        private void bones(List<BakedBone> bones) {
            for (int i = 0; i < bones.size(); i++) {
                BakedBone bone = bones.get(i);
                if (emissive && !bone.glows()) continue;
                poses.pushPose();
                try {
                    if (!applyBone(bone.source(), animator, overrides, boneTransform, poses, rotation)) continue;
                    surfaces(emissive ? bone.emissive() : bone.base());
                    bones(bone.children());
                } finally {
                    poses.popPose();
                }
            }
        }

        private void surfaces(List<Surface> surfaces) {
            PoseStack.Pose pose = poses.last();
            Matrix4f positionMatrix = null;
            Matrix3f normalMatrix = null;
            for (int i = 0; i < surfaces.size(); i++) {
                Surface surface = surfaces.get(i);
                BBModelResources.Material material = model.material(surface.texture());
                if (atlas != null && !atlas.equals(material.id())) continue;
                RenderType type = emissive ? material.emissive() : material.base();
                if (type == null) continue;
                if (direct != null) {
                    quads(direct, pose.pose(), pose.normal(), surface.quads());
                } else {
                    // Batch by texture without retaining a pose the stack can recycle.
                    if (positionMatrix == null) {
                        positionMatrix = new Matrix4f(pose.pose());
                        normalMatrix = new Matrix3f(pose.normal());
                    }
                    batches.computeIfAbsent(type, ignored -> new ArrayList<>())
                            .add(new Batch(positionMatrix, normalMatrix, surface.quads()));
                }
            }
        }

        private void flush() {
            for (Map.Entry<RenderType, List<Batch>> group : batches.entrySet()) {
                VertexConsumer consumer = buffers.getBuffer(group.getKey());
                List<Batch> surfaces = group.getValue();
                for (int i = 0; i < surfaces.size(); i++) {
                    Batch surface = surfaces.get(i);
                    quads(consumer, surface.position(), surface.normal(), surface.quads());
                }
            }
        }

        private void quads(VertexConsumer consumer, Matrix4f matrix, Matrix3f normals, List<Quad> quads) {
            for (int i = 0; i < quads.size(); i++) {
                Quad quad = quads.get(i);
                Vec unit = quad.normal();
                normals.transform(normal.set(unit.x(), unit.y(), unit.z()));
                float length = normal.lengthSquared();
                if (length > 0 && Float.isFinite(length)) {
                    normal.mul(1.0F / (float) Math.sqrt(length));
                } else {
                    normal.set(unit.x(), unit.y(), unit.z());
                }
                vertex(consumer, matrix, quad.a());
                vertex(consumer, matrix, quad.b());
                vertex(consumer, matrix, quad.c());
                vertex(consumer, matrix, quad.d());
            }
        }

        private void vertex(VertexConsumer consumer, Matrix4f matrix, Vertex vertex) {
            matrix.transformPosition(position.set(vertex.x(), vertex.y(), vertex.z()));
            consumer.vertex(position.x, position.y, position.z, red, green, blue, alpha,
                    vertex.u(), vertex.v(), overlay, light, normal.x, normal.y, normal.z);
        }

        private record Batch(Matrix4f position, Matrix3f normal, List<Quad> quads) {}
    }
}

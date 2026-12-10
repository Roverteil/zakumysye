package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.animation.BBAnimator.BoneOverride;
import com.example.backrooms.client.bbmodel.render.BBModelResources.Loaded;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public class BBEntityRenderer<T extends Entity> extends EntityRenderer<T> {
    private final ResourceLocation model;
    private final Function<T, BBAnimator> animator;
    private final Function<T, BoneOverride> overrides;
    private final Function<T, List<BBRenderLayer>> layers;

    public BBEntityRenderer(EntityRendererProvider.Context context, ResourceLocation model) {
        this(context, model, null, null, null);
    }

    public BBEntityRenderer(EntityRendererProvider.Context context, ResourceLocation model,
                            @Nullable Function<T, BBAnimator> animator, @Nullable Function<T, BoneOverride> overrides,
                            @Nullable Function<T, List<BBRenderLayer>> layers) {
        super(context);
        this.model = Objects.requireNonNull(model);
        this.animator = animator;
        this.overrides = overrides;
        this.layers = layers;
    }

    @Nullable
    protected BBAnimator prepare(T entity, Loaded model, float partialTick) {
        return animator == null ? null : animator.apply(entity);
    }

    protected void applyRootTransform(T entity, float entityYaw, float partialTick, PoseStack poses) {
        poses.mulPose(Axis.YP.rotationDegrees(180 - entityYaw));
    }

    @Override
    public void render(T entity, float entityYaw, float partialTick, PoseStack poses, MultiBufferSource buffers, int light) {
        Loaded loaded = BBModelResources.get(model);
        if (loaded != null && !entity.isInvisible()) {
            BBAnimator animation = prepare(entity, loaded, partialTick);
            int overlay = entity instanceof LivingEntity living
                    ? LivingEntityRenderer.getOverlayCoords(living, 0) : OverlayTexture.NO_OVERLAY;
            poses.pushPose();
            try {
                applyRootTransform(entity, entityYaw, partialTick, poses);
                BBModelRenderer.render(loaded, animation, overrides == null ? null : overrides.apply(entity),
                        poses, buffers, light, overlay, layers == null ? List.of() : layers.apply(entity));
            } finally {
                poses.popPose();
            }
        }
        super.render(entity, entityYaw, partialTick, poses, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        Loaded loaded = BBModelResources.get(model);
        return loaded == null ? MissingTextureAtlasSprite.getLocation() : loaded.texture(0);
    }
}

package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.animation.BBAnimator.BoneOverride;
import com.example.backrooms.client.bbmodel.render.BBModelResources.Loaded;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public class BBBlockEntityRenderer<T extends BlockEntity> implements BlockEntityRenderer<T> {
    private final ResourceLocation model;
    private final Function<T, BBAnimator> animator;
    private final Function<T, BoneOverride> overrides;
    private final Function<T, List<BBRenderLayer>> layers;

    public BBBlockEntityRenderer(ResourceLocation model) {
        this(model, null, null, null);
    }

    public BBBlockEntityRenderer(ResourceLocation model, @Nullable Function<T, BBAnimator> animator,
                                 @Nullable Function<T, BoneOverride> overrides,
                                 @Nullable Function<T, List<BBRenderLayer>> layers) {
        this.model = Objects.requireNonNull(model);
        this.animator = animator;
        this.overrides = overrides;
        this.layers = layers;
    }

    @Nullable
    protected BBAnimator prepare(T entity, Loaded model, float partialTick) {
        return animator == null ? null : animator.apply(entity);
    }

    protected List<BBRenderLayer> layers(T entity, Loaded model, float partialTick) {
        return layers == null ? List.of() : layers.apply(entity);
    }

    protected void applyRootTransform(T entity, float partialTick, PoseStack poses) {
        poses.translate(0.5F, 0, 0.5F);
        BlockState state = entity.getBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            if (facing != Direction.NORTH) poses.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        }
    }

    @Override
    public void render(T entity, float partialTick, PoseStack poses, MultiBufferSource buffers, int light, int overlay) {
        Loaded loaded = BBModelResources.get(model);
        if (loaded == null) return;
        BBAnimator animation = prepare(entity, loaded, partialTick);
        poses.pushPose();
        try {
            applyRootTransform(entity, partialTick, poses);
            BBModelRenderer.render(loaded, animation, overrides == null ? null : overrides.apply(entity),
                    poses, buffers, light, overlay, layers(entity, loaded, partialTick));
        } finally {
            poses.popPose();
        }
    }
}

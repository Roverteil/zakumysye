package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.animation.BBAnimator.BoneOverride;
import com.example.backrooms.client.bbmodel.model.BBModel.Display;
import com.example.backrooms.client.bbmodel.render.BBGeometry.Bounds;
import com.example.backrooms.client.bbmodel.render.BBModelResources.Loaded;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

public class BBItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final float DEGREES = (float) Math.PI / 180;
    private final ResourceLocation model;
    private final Map<ItemDisplayContext, Display> fallback;
    private final Function<ItemStack, BBAnimator> animator;
    private final Function<ItemStack, BoneOverride> overrides;
    private final Function<ItemStack, List<BBRenderLayer>> layers;

    public BBItemRenderer(ResourceLocation model, Map<ItemDisplayContext, Display> fallback, List<BBRenderLayer> layers) {
        this(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels(),
                model, fallback, null, null, constantLayers(layers));
    }

    public BBItemRenderer(BlockEntityRenderDispatcher dispatcher, EntityModelSet models, ResourceLocation model,
                          @Nullable Function<ItemStack, BBAnimator> animator, @Nullable Function<ItemStack, BoneOverride> overrides,
                          @Nullable Function<ItemStack, List<BBRenderLayer>> layers) {
        this(dispatcher, models, model, Map.of(), animator, overrides, layers);
    }

    public BBItemRenderer(BlockEntityRenderDispatcher dispatcher, EntityModelSet models, ResourceLocation model,
                          Map<ItemDisplayContext, Display> fallback,
                          @Nullable Function<ItemStack, BBAnimator> animator, @Nullable Function<ItemStack, BoneOverride> overrides,
                          @Nullable Function<ItemStack, List<BBRenderLayer>> layers) {
        super(dispatcher, models);
        this.model = Objects.requireNonNull(model);
        this.fallback = Map.copyOf(fallback);
        this.animator = animator;
        this.overrides = overrides;
        this.layers = layers;
    }

    private static Function<ItemStack, List<BBRenderLayer>> constantLayers(List<BBRenderLayer> layers) {
        List<BBRenderLayer> immutable = List.copyOf(layers);
        return stack -> immutable;
    }

    @Nullable
    protected BBAnimator prepare(ItemStack stack, Loaded model, ItemDisplayContext context) {
        return animator == null ? null : animator.apply(stack);
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poses, MultiBufferSource buffers,
                             int light, int overlay) {
        Loaded loaded = BBModelResources.get(model);
        if (loaded == null) return;
        BBAnimator animation = prepare(stack, loaded, context);
        poses.pushPose();
        try {
            applyRootTransform(stack, loaded, context, poses);
            BBModelRenderer.render(loaded, animation, overrides == null ? null : overrides.apply(stack),
                    poses, buffers, light, overlay, layers == null ? List.of() : layers.apply(stack));
        } finally {
            poses.popPose();
        }
    }

    protected void applyRootTransform(ItemStack stack, Loaded model, ItemDisplayContext context, PoseStack poses) {
        poses.translate(0.5F, 0.5F, 0.5F);
        Bounds bounds = model.geometry().bounds();
        Display display = display(model, context);
        boolean mirror = false;
        if (display == null) {
            ItemDisplayContext right = switch (context) {
                case FIRST_PERSON_LEFT_HAND -> ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
                case THIRD_PERSON_LEFT_HAND -> ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
                default -> null;
            };
            if (right != null) {
                display = display(model, right);
                mirror = display != null;
            }
        }
        if (display != null) {
            float sign = mirror ? -1 : 1;
            Vec t = display.translation();
            Vec r = display.rotation();
            poses.translate(sign * t.x(), t.y(), t.z());
            poses.mulPose(new Quaternionf().rotationXYZ(r.x(), sign * r.y(), sign * r.z()));
            BBModelRenderer.scale(poses, display.scale());
        } else {
            if (context == ItemDisplayContext.GUI) {
                poses.mulPose(new Quaternionf().rotationXYZ(30 * DEGREES, 225 * DEGREES, 0));
            }
            float scale = bounds.longestSide() > 0 ? 0.75F / bounds.longestSide() : 1;
            poses.scale(scale, scale, scale);
        }
        poses.translate(-bounds.centerX(), -bounds.centerY(), -bounds.centerZ());
    }

    @Nullable
    private Display display(Loaded model, ItemDisplayContext context) {
        Display display = model.model().displays().get(context.getSerializedName());
        return display != null ? display : fallback.get(context);
    }
}

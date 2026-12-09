package com.example.backrooms.client.entity;

import com.example.backrooms.entity.YellowSlime;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.SlimeModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

final class SlimeInsideItemLayer extends RenderLayer<YellowSlime, SlimeModel<YellowSlime>> {
    private final ItemRenderer itemRenderer;
    private final Runnable flushPass;

    SlimeInsideItemLayer(RenderLayerParent<YellowSlime, SlimeModel<YellowSlime>> parent,
                         ItemRenderer itemRenderer, Runnable flushPass) {
        super(parent);
        this.itemRenderer = itemRenderer;
        this.flushPass = flushPass;
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, YellowSlime slime,
                       float limbSwing, float limbAmount, float partialTick, float age, float yaw, float pitch) {
        ItemStack item = slime.getInsideItem();
        if (item.isEmpty() || slime.isInvisible()) {
            return;
        }
        flushPass.run();
        float time = age + slime.getId();
        pose.pushPose();
        pose.translate(0.0F, 1.25F + 0.03F * Mth.sin(time * 0.12F), 0.0F);
        pose.mulPose(Axis.ZP.rotationDegrees(180.0F + 7.0F * Mth.sin(time * 0.08F)));
        pose.mulPose(Axis.YP.rotationDegrees(time * 2.0F % 360.0F));
        pose.scale(0.35F, 0.35F, 0.35F);
        itemRenderer.renderStatic(item, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY,
                pose, buffers, slime.level(), slime.getId());
        pose.popPose();
        flushPass.run();
    }
}

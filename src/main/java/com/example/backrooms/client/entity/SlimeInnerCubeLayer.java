package com.example.backrooms.client.entity;

import com.example.backrooms.entity.YellowSlime;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.SlimeModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;

final class SlimeInnerCubeLayer extends RenderLayer<YellowSlime, SlimeModel<YellowSlime>> {
    private final ModelPart cube;

    SlimeInnerCubeLayer(RenderLayerParent<YellowSlime, SlimeModel<YellowSlime>> parent, ModelPart root) {
        super(parent);
        cube = root.getChild("cube");
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, YellowSlime slime,
                       float limbSwing, float limbAmount, float partialTick, float age, float yaw, float pitch) {
        if (!slime.isInvisible()) {
            cube.render(pose, buffers.getBuffer(RenderType.entityTranslucentCull(getTextureLocation(slime))),
                    light, LivingEntityRenderer.getOverlayCoords(slime, 0.0F), 1.0F, 1.0F, 1.0F, 0.65F);
        }
    }
}

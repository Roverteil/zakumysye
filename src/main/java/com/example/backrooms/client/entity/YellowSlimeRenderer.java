package com.example.backrooms.client.entity;

import com.example.backrooms.Backrooms;
import com.example.backrooms.entity.YellowSlime;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import net.minecraft.client.model.SlimeModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.SlimeOuterLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.model.pipeline.VertexConsumerWrapper;

import java.util.LinkedHashMap;
import java.util.Map;

public final class YellowSlimeRenderer extends MobRenderer<YellowSlime, SlimeModel<YellowSlime>> {
    private static final ResourceLocation TEXTURE =
            new ResourceLocation(Backrooms.MOD_ID, "textures/entity/slime_yellow.png");
    private final MultiBufferSource.BufferSource passes = createPassBuffers();

    public YellowSlimeRenderer(EntityRendererProvider.Context context) {
        super(context, new SlimeModel<>(context.bakeLayer(ModelLayers.SLIME)), 0.25F);
        addLayer(new SlimeInsideItemLayer(this, context.getItemRenderer(), passes::endBatch));
        addLayer(new SlimeInnerCubeLayer(this, context.bakeLayer(ModelLayers.SLIME)));
        addLayer(new SlimeOuterLayer<>(this, context.getModelSet()) {
            @Override
            public void render(PoseStack pose, MultiBufferSource buffers, int light, YellowSlime slime,
                               float limbSwing, float limbAmount, float partialTick, float age, float yaw, float pitch) {
                super.render(pose, type -> outerVertex(buffers, type), light, slime,
                        limbSwing, limbAmount, partialTick, age, yaw, pitch);
            }
        });
    }

    @Override
    public void render(YellowSlime slime, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        shadowRadius = 0.25F * slime.getSize();
        model.root().getChild("cube").visible = false;
        // Keep the item and both gel passes ordered without flushing other entities' buffers.
        super.render(slime, yaw, partialTick, pose, type -> orderedVertex(buffers, type), light);
        passes.endBatch();
    }

    @Override
    protected void scale(YellowSlime slime, PoseStack pose, float partialTick) {
        pose.scale(0.999F, 0.999F, 0.999F);
        pose.translate(0.0F, 0.001F, 0.0F);
        float size = slime.getSize();
        float squish = Mth.lerp(partialTick, slime.oSquish, slime.squish) / (size * 0.5F + 1.0F);
        float stretch = 1.0F / (squish + 1.0F);
        pose.scale(stretch * size, size / stretch, stretch * size);
    }

    @Override
    public ResourceLocation getTextureLocation(YellowSlime slime) {
        return TEXTURE;
    }

    private VertexConsumer orderedVertex(MultiBufferSource buffers, RenderType type) {
        if (buffers instanceof OutlineBufferSource outlines) {
            if (type.isOutline()) {
                return outlines.getBuffer(type);
            }
            if (type.outline().isPresent()) {
                return VertexMultiConsumer.create(outlines.getBuffer(type.outline().get()), passes.getBuffer(type));
            }
        }
        return passes.getBuffer(type);
    }

    private static VertexConsumer outerVertex(MultiBufferSource buffers, RenderType type) {
        VertexConsumer vertices = buffers.getBuffer(type);
        if (type.isOutline()) {
            return vertices;
        }
        return new VertexConsumerWrapper(vertices) {
            @Override
            public VertexConsumer color(int red, int green, int blue, int alpha) {
                // The supplied shell texture already has alpha; keep it thinner than the inner cube.
                return super.color(red, green, blue, Math.round(alpha * 0.60F));
            }
        };
    }

    private static MultiBufferSource.BufferSource createPassBuffers() {
        Map<RenderType, BufferBuilder> glint = new LinkedHashMap<>();
        for (RenderType type : new RenderType[]{RenderType.armorGlint(), RenderType.armorEntityGlint(),
                RenderType.glint(), RenderType.glintDirect(), RenderType.glintTranslucent(),
                RenderType.entityGlint(), RenderType.entityGlintDirect()}) {
            glint.put(type, new BufferBuilder(256));
        }
        return MultiBufferSource.immediateWithBuffers(glint, new BufferBuilder(4096));
    }
}

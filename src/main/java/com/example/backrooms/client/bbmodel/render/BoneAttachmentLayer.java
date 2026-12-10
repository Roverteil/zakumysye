package com.example.backrooms.client.bbmodel.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

import java.util.Objects;

public record BoneAttachmentLayer(String bone, Attachment attachment) implements BBRenderLayer {
    public BoneAttachmentLayer {
        Objects.requireNonNull(bone);
        Objects.requireNonNull(attachment);
    }

    @FunctionalInterface
    public interface Attachment {
        void render(PoseStack poses, MultiBufferSource buffers, int light, int overlay);
    }

    @Override
    public void render(BBModelRenderer.LayerContext context) {
        context.atBone(bone, poses -> attachment.render(poses, context.buffers(), context.light(), context.overlay()));
    }
}

package com.example.backrooms.client.bbmodel.armor;

import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.render.BBModelRenderer;
import com.example.backrooms.client.bbmodel.render.BBModelResources;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

final class BBArmorModel extends HumanoidModel<LivingEntity> {
    private static final Map<String, Binding> BINDINGS = Map.of(
        "armorHead", new Binding(EquipmentSlot.HEAD, Part.HEAD),
        "armorBody", new Binding(EquipmentSlot.CHEST, Part.BODY),
        "armorRightArm", new Binding(EquipmentSlot.CHEST, Part.RIGHT_ARM),
        "armorLeftArm", new Binding(EquipmentSlot.CHEST, Part.LEFT_ARM),
        "armorWaist", new Binding(EquipmentSlot.LEGS, Part.BODY),
        "armorRightLeg", new Binding(EquipmentSlot.LEGS, Part.RIGHT_LEG),
        "armorLeftLeg", new Binding(EquipmentSlot.LEGS, Part.LEFT_LEG),
        "armorRightBoot", new Binding(EquipmentSlot.FEET, Part.RIGHT_LEG),
        "armorLeftBoot", new Binding(EquipmentSlot.FEET, Part.LEFT_LEG)
    );

    private final BBModelResources.Loaded loaded;
    private final Set<String> rootNames;
    private final EquipmentSlot slot;
    private final BBAnimator animator;
    private final ResourceLocation atlas;
    private final BBAnimator.BoneOverride visibility = this::applyVisibility;
    private final BBModelRenderer.BoneTransform boneTransform = this::bind;
    private boolean baseRendered;

    BBArmorModel(BBModelResources.Loaded loaded, Set<String> rootNames, EquipmentSlot slot, BBAnimator animator,
                 ResourceLocation atlas) {
        super(emptyModel());
        this.loaded = loaded;
        this.rootNames = rootNames;
        this.slot = slot;
        this.animator = animator;
        this.atlas = atlas;
    }

    static EquipmentSlot slotFor(String bone) {
        Binding binding = BINDINGS.get(bone);
        return binding == null ? null : binding.slot();
    }

    boolean takeBaseRendered() {
        boolean result = baseRendered;
        baseRendered = false;
        return result;
    }

    @Override
    public void renderToBuffer(PoseStack pose, VertexConsumer consumer, int light, int overlay,
                               float red, float green, float blue, float alpha) {
        renderArmor(pose, consumer, light, overlay, red, green, blue, alpha);
        baseRendered = true;
    }

    void renderArmor(PoseStack pose, VertexConsumer consumer, int light, int overlay,
                     float red, float green, float blue, float alpha) {
        BBModelRenderer.renderTo(loaded, animator, visibility, pose, consumer, light, overlay,
            red, green, blue, alpha, boneTransform, atlas);
    }

    void renderEmissive(PoseStack pose, MultiBufferSource buffers, int overlay) {
        BBModelRenderer.renderEmissive(loaded, animator, visibility, pose, buffers, overlay,
            1.0F, 1.0F, 1.0F, 1.0F, boneTransform);
    }

    private void applyVisibility(String name, BBAnimator.Pose pose) {
        if (!rootNames.contains(name)) return;
        Binding binding = BINDINGS.get(name);
        if (binding == null || binding.slot() != slot || !part(binding.part()).visible) pose.visible(false);
    }

    private ModelPart part(Part binding) {
        return switch (binding) {
            case HEAD -> head;
            case BODY -> body;
            case RIGHT_ARM -> rightArm;
            case LEFT_ARM -> leftArm;
            case RIGHT_LEG -> rightLeg;
            case LEFT_LEG -> leftLeg;
        };
    }

    private boolean bind(BBModel.Bone bone, PoseStack pose) {
        if (!rootNames.contains(bone.name())) return false;
        Binding binding = BINDINGS.get(bone.name());
        if (young) {
            // Match the head/body transforms used by vanilla's HumanoidModel.
            if (binding.part() == Part.HEAD) {
                pose.scale(0.75F, 0.75F, 0.75F);
                pose.translate(0.0F, 1.0F, 0.0F);
            } else {
                pose.scale(0.5F, 0.5F, 0.5F);
                pose.translate(0.0F, 1.5F, 0.0F);
            }
        }
        part(binding.part()).translateAndRotate(pose);

        // Match LivingEntityRenderer's X/Y flip in part-local coordinates while keeping the authored -Z front.
        pose.last().pose().scale(-1.0F, -1.0F, 1.0F);
        pose.last().normal().scale(-1.0F, -1.0F, 1.0F);
        return true;
    }

    private static ModelPart emptyModel() {
        return new ModelPart(List.of(), Map.of(
            "head", emptyPart(), "hat", emptyPart(), "body", emptyPart(),
            "right_arm", emptyPart(), "left_arm", emptyPart(),
            "right_leg", emptyPart(), "left_leg", emptyPart()
        ));
    }

    private static ModelPart emptyPart() {
        return new ModelPart(List.of(), Map.of());
    }

    private enum Part { HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }
    private record Binding(EquipmentSlot slot, Part part) {}
}

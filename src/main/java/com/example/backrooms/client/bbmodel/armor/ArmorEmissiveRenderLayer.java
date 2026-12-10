package com.example.backrooms.client.bbmodel.armor;

import com.example.backrooms.Backrooms;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.Util;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ArmorEmissiveRenderLayer<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    private static final EquipmentSlot[] SLOTS = {
        EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.HEAD
    };

    private ArmorEmissiveRenderLayer(LivingEntityRenderer<T, M> renderer) {
        super(renderer);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        Set<LivingEntityRenderer<?, ?>> attached = Collections.newSetFromMap(new IdentityHashMap<>());
        for (String skin : event.getSkins()) {
            LivingEntityRenderer<?, ?> renderer = event.getSkin(skin);
            attach(renderer, attached);
        }
        for (var type : BuiltInRegistries.ENTITY_TYPE) attach(livingRenderer(event, type), attached);
    }

    private static <E extends LivingEntity, N extends EntityModel<E>> void attach(
        LivingEntityRenderer<E, N> renderer, Set<LivingEntityRenderer<?, ?>> attached
    ) {
        if (renderer != null && renderer.getModel() instanceof HumanoidModel<?> && attached.add(renderer)) {
            renderer.addLayer(new ArmorEmissiveRenderLayer<>(renderer));
        }
    }

    @SuppressWarnings("unchecked")
    private static LivingEntityRenderer<?, ?> livingRenderer(EntityRenderersEvent.AddLayers event, EntityType<?> type) {
        try {
            // Forge 47.2.0 casts inside getRenderer; the registry also contains nonliving types.
            return event.getRenderer((EntityType<? extends LivingEntity>) type);
        } catch (ClassCastException nonlivingRenderer) {
            return null;
        }
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float limbSwing,
                       float limbSwingAmount, float partialTick, float age, float headYaw, float headPitch) {
        MultiBufferSource discoveredGlow = null;
        for (var slot : SLOTS) {
            var state = BBArmorItemExtensions.renderedState(entity, slot);
            if (state == null) continue;
            if (state.emissiveMask == null) {
                if (discoveredGlow == null) discoveredGlow = type -> buffers.getBuffer(EmissiveType.withArmorOffset(type));
                state.model.renderEmissive(pose, discoveredGlow, OverlayTexture.NO_OVERLAY);
            } else {
                var type = RenderType.entityTranslucentEmissive(state.emissiveMask, false);
                var consumer = buffers.getBuffer(EmissiveType.withArmorOffset(type));
                state.model.renderArmor(pose, consumer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
            }
        }
    }

    private static final class EmissiveType extends RenderType {
        private static final Function<RenderType, RenderType> WITH_ARMOR_OFFSET = Util.memoize(EmissiveType::new);

        private static RenderType withArmorOffset(RenderType emissive) {
            return WITH_ARMOR_OFFSET.apply(emissive);
        }

        private EmissiveType(RenderType emissive) {
            // Match the view offset used by vanilla when writing armor depth.
            super("backrooms_armor_emissive", emissive.format(), emissive.mode(), emissive.bufferSize(),
                emissive.affectsCrumbling(), true,
                () -> {
                    emissive.setupRenderState();
                    VIEW_OFFSET_Z_LAYERING.setupRenderState();
                }, () -> {
                    VIEW_OFFSET_Z_LAYERING.clearRenderState();
                    emissive.clearRenderState();
                });
        }
    }
}

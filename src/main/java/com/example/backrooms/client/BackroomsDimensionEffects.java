package com.example.backrooms.client;

import com.example.backrooms.Backrooms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class BackroomsDimensionEffects extends DimensionSpecialEffects.OverworldEffects {
    private BackroomsDimensionEffects() {
    }

    @SubscribeEvent
    public static void register(RegisterDimensionSpecialEffectsEvent event) {
        event.register(new ResourceLocation(Backrooms.MOD_ID, "interior"), new BackroomsDimensionEffects());
    }

    @Override
    public SkyType skyType() {
        return SkyType.NONE;
    }

    @Override
    public float getCloudHeight() {
        return Float.NaN;
    }

    @Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class FogEvents {
        private FogEvents() {
        }

        @SubscribeEvent
        public static void matchFogToVoid(ViewportEvent.ComputeFogColor event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level != null && level.effects() instanceof BackroomsDimensionEffects
                    && event.getCamera().getFluidInCamera() == FogType.NONE) {
                // The framebuffer clear and distant terrain use the same color, after night vision.
                event.setRed(0.0F);
                event.setGreen(0.0F);
                event.setBlue(0.0F);
            }
        }
    }
}

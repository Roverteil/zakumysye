package com.example.backrooms;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class Sounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, Backrooms.MOD_ID);

    public static final RegistryObject<SoundEvent> BUZZING_LAMP_AMBIENT =
            registerSoundEvent("buzzing_lamp_ambient");
    public static final RegistryObject<SoundEvent> ANCHOR_SWITCH_ON = registerSoundEvent("reality_anchor.switch_on");
    public static final RegistryObject<SoundEvent> ANCHOR_SWITCH_OFF = registerSoundEvent("reality_anchor.switch_off");
    public static final RegistryObject<SoundEvent> ANCHOR_CONTROLS_TEST = registerSoundEvent("reality_anchor.controls_test");
    public static final RegistryObject<SoundEvent> ANCHOR_POWER_FAILURE = registerSoundEvent("reality_anchor.power_failure");
    public static final RegistryObject<SoundEvent> ANCHOR_OPERATING_LOOP = registerSoundEvent("reality_anchor.operating_loop");

    private static RegistryObject<SoundEvent> registerSoundEvent(String name) {
        ResourceLocation id = new ResourceLocation(Backrooms.MOD_ID, name);
        return SOUND_EVENTS.register(name, () -> SoundEvent.createVariableRangeEvent(id));
    }

    public static void register(IEventBus eventBus) {
        SOUND_EVENTS.register(eventBus);
    }
}

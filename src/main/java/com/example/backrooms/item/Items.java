package com.example.backrooms.item;

import com.example.backrooms.Backrooms;
import com.example.backrooms.entity.ModEntities;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class Items {
    // Set up deferred item registration.
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, Backrooms.MOD_ID);

    // Queue the item for registration.
    public static final RegistryObject<Item> OLD_PLANKS = ITEMS.register("old_planks",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> RUST_METAL_SCRAP = ITEMS.register("rust_metal_scrap",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> TEST_BATTERY = ITEMS.register("test_battery", TestBatteryItem::new);
    public static final RegistryObject<Item> SLIME_BALL_YELLOW = ITEMS.register("slime_ball_yellow",
            () -> new Item(new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(2)
                    .saturationMod(0.1F)
                    .effect(() -> new MobEffectInstance(MobEffects.CONFUSION, 100, 0), 1.0F)
                    .build())));
    public static final RegistryObject<Item> YELLOW_SLIME_SPAWN_EGG = ITEMS.register("yellow_slime_spawn_egg",
            () -> new ForgeSpawnEggItem(ModEntities.YELLOW_SLIME, 0xD4A723, 0xFFF080, new Item.Properties()));
    // CreativeModeTabs assigns tabs through displayItems; 1.20.1 has no .tab().

    // Attach the deferred register to the event bus.
    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}

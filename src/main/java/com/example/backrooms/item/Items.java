package com.example.backrooms.item;

import com.example.backrooms.Backrooms;
import net.minecraft.world.item.Item;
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
    // CreativeModeTabs assigns tabs through displayItems; 1.20.1 has no .tab().

    // Attach the deferred register to the event bus.
    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}

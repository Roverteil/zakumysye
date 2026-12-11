package com.example.backrooms;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.item.Items;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public class CreativeModeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Backrooms.MOD_ID);

    // Backrooms blocks tab.
    public static final RegistryObject<CreativeModeTab> BACKROOMS_BLOCKS_TAB = CREATIVE_MODE_TABS.register("backrooms_blocks_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.backrooms_blocks_tab"))
                    .icon(() -> new ItemStack(Blocks.YELLOW_WALLPAPER.get()))
                    .displayItems((params, output) -> {
                        output.accept(Blocks.YELLOW_OFFICE_CEILING.get());
                        // Use the list of all 16 carpets from Blocks without registry lookups.
                        for (RegistryObject<Block> carpet : Blocks.WET_CARPETS) {
                            output.accept(carpet.get());
                        }
                        output.accept(Blocks.YELLOW_WALLPAPER.get());
                        output.accept(Blocks.YELLOW_WALLPAPER_DECORATIVE.get());
                        output.accept(Blocks.CHARRED_WALLPAPER.get());
                        output.accept(Blocks.BUZZING_LAMP.get());
                        output.accept(Blocks.STEADY_BUZZING_LAMP.get());
                        output.accept(Blocks.BUZZING_LAMP_BROKEN.get());
                        output.accept(Blocks.TRAP_LAMP.get());
                        output.accept(Blocks.REALITY_ANCHOR.get());
                        output.accept(Blocks.DEACTIVATED_REALITY_ANCHOR.get());
                        output.accept(Blocks.REALITY_FAILURE_1.get());
                        output.accept(Blocks.SLIME_BLOCK_YELLOW.get());
                    })
                    .build());

    // Backrooms materials tab.
    public static final RegistryObject<CreativeModeTab> BACKROOMS_MATERIALS_TAB = CREATIVE_MODE_TABS.register("backrooms_materials_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.backrooms_materials_tab"))
                    .icon(() -> new ItemStack(Items.OLD_PLANKS.get()))
                    .displayItems((params, output) -> {
                        output.accept(Items.OLD_PLANKS.get());
                        output.accept(Items.RUST_METAL_SCRAP.get());
                        output.accept(Items.SLIME_BALL_YELLOW.get());
                    })
                    .build());

    public static final RegistryObject<CreativeModeTab> BACKROOMS_EQUIPMENT_TAB = CREATIVE_MODE_TABS.register("backrooms_equipment_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.backrooms_equipment_tab"))
                    .icon(() -> new ItemStack(Items.RUST_METAL_SCRAP_PICKAXE.get()))
                    .displayItems((params, output) -> {
                        output.accept(Items.RUST_METAL_SCRAP_SWORD.get());
                        output.accept(Items.RUST_METAL_SCRAP_PICKAXE.get());
                        output.accept(Items.RUST_METAL_SCRAP_AXE.get());
                        output.accept(Items.RUST_METAL_SCRAP_SHOVEL.get());
                        output.accept(Items.RUST_METAL_SCRAP_HOE.get());
                        output.accept(Items.RUST_METAL_SCRAP_HELMET.get());
                        output.accept(Items.RUST_METAL_SCRAP_CHESTPLATE.get());
                        output.accept(Items.RUST_METAL_SCRAP_LEGGINGS.get());
                        output.accept(Items.RUST_METAL_SCRAP_BOOTS.get());
                    })
                    .build());

    // Backrooms utility tab: builder markers and tools unavailable in survival.
    public static final RegistryObject<CreativeModeTab> BACKROOMS_UTILITY_TAB = CREATIVE_MODE_TABS.register("backrooms_utility_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.backrooms_utility_tab"))
                    .icon(() -> new ItemStack(Blocks.SHAFT_MARKER.get()))
                    .displayItems((params, output) -> {
                        output.accept(Blocks.SHAFT_MARKER.get());
                        output.accept(Items.YELLOW_SLIME_SPAWN_EGG.get());
                        output.accept(Items.TEST_BATTERY.get());
                    })
                    .build());

    public static void register(IEventBus eventBus) {
        CREATIVE_MODE_TABS.register(eventBus);
    }
}

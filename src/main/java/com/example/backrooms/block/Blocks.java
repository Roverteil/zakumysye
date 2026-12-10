package com.example.backrooms.block;

import com.example.backrooms.Backrooms;
import com.example.backrooms.item.Items;
import com.example.backrooms.item.RealityAnchorBlockItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

public class Blocks {
    // Set up deferred registration for ForgeRegistries.BLOCKS.
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, Backrooms.MOD_ID);

    // Block registrations.


    // Generic helper for registering a block and its BlockItem.
    private static <T extends Block> RegistryObject<T> registerBlock(String name, Supplier<T> block) {
        // Register the block itself.
        RegistryObject<T> toReturn = BLOCKS.register(name, block);
        // Register the corresponding item so the block can be held in inventory.
        registerBlockItem(name, toReturn);
        return toReturn;
    }

    // Register the BlockItem; CreativeModeTabs assigns its tab.
    private static <T extends Block> RegistryObject<Item> registerBlockItem(String name, RegistryObject<T> block) {
        return Items.ITEMS.register(name, () -> new BlockItem(block.get(),
                new Item.Properties()));
    }

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
    }

    public static final RegistryObject<Block> YELLOW_OFFICE_CEILING = registerBlock("yellow_office_ceiling",
            () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE)
                    .strength(1.5f, 6.0f))); // strength(hardness, resistance)

    public static final RegistryObject<Block> SLIME_BLOCK_YELLOW = registerBlock("slime_block_yellow",
            YellowSlimeBlock::new);

    // --- Colored carpets ---
    private static final List<RegistryObject<Block>> WET_CARPETS_MUTABLE = new ArrayList<>();
    /** All 16 carpets in DyeColor order, used by the creative tab. */
    public static final List<RegistryObject<Block>> WET_CARPETS = Collections.unmodifiableList(WET_CARPETS_MUTABLE);

    static {
        for (DyeColor color : DyeColor.values()) {
            String blockName = "wet_carpet_" + color.getSerializedName();
            WET_CARPETS_MUTABLE.add(registerBlock(blockName, WetCarpetBlock::new));
        }
    }

    /** The yellow carpet, for code that needs that specific color (the Level 0 floor). */
    public static final RegistryObject<Block> WET_CARPET_YELLOW = WET_CARPETS_MUTABLE.get(DyeColor.YELLOW.getId());

    /**
     * Invisible, non-colliding shaft marker for bridges over the void and other
     * prefabs that need a shaft cut at a specific point. In the spec, place it
     * under the carpet at y=0. During NBT placement, the generator replaces it
     * with air, cuts the shaft downward, and adds a wallpaper rim (see
     * tryPlacePrefab/dressShaftRim). It does not remain in the generated world.
     * Available in the utility tab.
     */
    public static final RegistryObject<Block> SHAFT_MARKER = registerBlock("shaft_marker",
            ShaftMarkerBlock::new);

    // --- Wallpaper ---
    public static final RegistryObject<Block> YELLOW_WALLPAPER = registerBlock("yellow_wallpaper",
            YellowWallpaperBlock::new); // A constructor reference is shorter than () -> new ...().
    public static final RegistryObject<Block> YELLOW_WALLPAPER_DECORATIVE = registerBlock("yellow_wallpaper_decorative",
            YellowWallpaperBlock::new);
    public static final RegistryObject<Block> CHARRED_WALLPAPER = registerBlock("charred_wallpaper",
            CharredWallpaperBlock::new);

    // Lamps.
    public static final RegistryObject<Block> BUZZING_LAMP = registerBlock("buzzing_lamp",
            BuzzingLampBlock::new);
    /** Steady buzzing lamp (lamp phase 1): 70% of regular lamps; does not flicker. */
    public static final RegistryObject<Block> STEADY_BUZZING_LAMP = registerBlock("steady_buzzing_lamp",
            SteadyLampBlock::new);
    public static final RegistryObject<Block> BUZZING_LAMP_BROKEN = registerBlock("buzzing_lamp_broken",
            BrokenLampBlock::new);
    public static final RegistryObject<Block> TRAP_LAMP = registerBlock("trap_lamp",
            TrapLampBlock::new);

    public static final RegistryObject<Block> REALITY_ANCHOR = BLOCKS.register("reality_anchor",
            RealityAnchorBlock::new);
    public static final RegistryObject<Item> REALITY_ANCHOR_ITEM = Items.ITEMS.register("reality_anchor",
            () -> new RealityAnchorBlockItem(REALITY_ANCHOR.get(), new Item.Properties()));

    // Deactivated reality anchor: decorative variant with no light or chunk freezing.
    // Placeholder texture: textures/block/deactivated_reality_anchor.png
    public static final RegistryObject<Block> DEACTIVATED_REALITY_ANCHOR = registerBlock("deactivated_reality_anchor",
            DeactivatedRealityAnchorBlock::new);

    // Reality Failure 1 is Level 0's bedrock (top and under-floor slabs, and prefab casing).
    // Bypass registerBlock(): a custom item glitches the name in real time.
    public static final RegistryObject<Block> REALITY_FAILURE_1 =
            BLOCKS.register("reality_failure_1", RealityFailure1Block::new);
    public static final RegistryObject<Item> REALITY_FAILURE_1_ITEM =
            Items.ITEMS.register("reality_failure_1",
                    () -> new RealityFailureBlockItem(REALITY_FAILURE_1.get(), new Item.Properties()));
}

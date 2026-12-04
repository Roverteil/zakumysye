package com.example.backrooms.world.gen;

import com.example.backrooms.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block palettes by style. Sublevels reuse the same mechanics with different blocks.
 * Resolve RegistryObject at runtime; these methods run only during generation.
 */
public class LevelPalettes {
    public record LevelPalette(BlockState floor, BlockState wall, BlockState ceiling) {
    }

    public static LevelPalette get(String style) {
        if (LevelStyles.ICY_ROOMS.equals(style)) {
            return new LevelPalette(
                    net.minecraft.world.level.block.Blocks.PACKED_ICE.defaultBlockState(),
                    net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState(),
                    net.minecraft.world.level.block.Blocks.BLUE_ICE.defaultBlockState());
        }
        return new LevelPalette(
                Blocks.WET_CARPET_YELLOW.get().defaultBlockState(),
                Blocks.YELLOW_WALLPAPER.get().defaultBlockState(),
                Blocks.YELLOW_OFFICE_CEILING.get().defaultBlockState());
    }

    /**
     * Remap NBT prefab blocks to the current style. Author prefabs with level0 blocks;
     * sublevels place the same NBT with substitutions, so no duplicate files are needed.
     */
    public static BlockState swapForStyle(String style, BlockState state) {
        if (!LevelStyles.ICY_ROOMS.equals(style)) {
            return state;
        }
        Block b = state.getBlock();
        if (b == Blocks.YELLOW_WALLPAPER.get()) {
            return net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState();
        }
        if (b == Blocks.WET_CARPET_YELLOW.get()) {
            return net.minecraft.world.level.block.Blocks.PACKED_ICE.defaultBlockState();
        }
        if (b == Blocks.YELLOW_OFFICE_CEILING.get()) {
            return net.minecraft.world.level.block.Blocks.BLUE_ICE.defaultBlockState();
        }
        if (b == Blocks.YELLOW_WALLPAPER_DECORATIVE.get()) {
            return net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState();
        }
        return state;
    }
}

package com.example.backrooms.world.gen;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import static com.example.backrooms.world.gen.level0.Level0Constants.*;

/** A view of fillBase before decoration; does not resolve phases or place prefabs. */
final class Level0BaseColumn {
    static NoiseColumn create(LevelHeightAccessor level, LevelPalettes.LevelPalette palette, BlockState cap) {
        int minY = level.getMinBuildHeight();
        int endY = Math.min(level.getMaxBuildHeight(), CAP_Y + 1);
        BlockState[] states = new BlockState[Math.max(0, endY - minY)];
        for (int i = 0; i < states.length; i++) {
            int y = minY + i;
            if (y < BOTTOM_CAP_Y) {
                states[i] = Blocks.AIR.defaultBlockState();
            } else if (y == BOTTOM_CAP_Y || y == UNDER_FLOOR_Y || y == CAP_Y) {
                states[i] = cap;
            } else if (y == FLOOR_Y) {
                states[i] = palette.floor();
            } else if (y == CEIL_Y) {
                states[i] = palette.ceiling();
            } else {
                states[i] = palette.wall();
            }
        }
        return new NoiseColumn(minY, states);
    }

    /** ChunkGenerator returns the first free Y, not the Y of the last matching block. */
    static int firstFreeHeight(NoiseColumn column, Heightmap.Types type, LevelHeightAccessor level) {
        for (int y = Math.min(CAP_Y, level.getMaxBuildHeight() - 1); y >= level.getMinBuildHeight(); y--) {
            if (type.isOpaque().test(column.getBlock(y))) {
                return y + 1;
            }
        }
        return level.getMinBuildHeight();
    }

    private Level0BaseColumn() {
    }
}

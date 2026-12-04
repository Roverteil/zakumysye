package com.example.backrooms.world.gen;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;

public final class Level0BaseColumnTest {
    public static void main(String[] args) {
        GenerationTestSupport.bootstrap();
        // Synthetic palette avoids RegistryObject.get() before Forge mod registration.
        var palette = new LevelPalettes.LevelPalette(Blocks.WHITE_WOOL.defaultBlockState(),
                Blocks.STONE.defaultBlockState(), Blocks.GLASS.defaultBlockState());
        BlockState cap = Blocks.BEDROCK.defaultBlockState();
        for (int[] bounds : new int[][]{{0, 256}, {-64, 384}, {0, 32}, {32, 16}, {48, 16}, {-64, 32}}) {
            LevelHeightAccessor height = LevelHeightAccessor.create(bounds[0], bounds[1]);
            NoiseColumn column = Level0BaseColumn.create(height, palette, cap);
            for (int y = height.getMinBuildHeight() - 1; y <= height.getMaxBuildHeight(); y++) {
                BlockState expected = expected(y, height, palette, cap);
                check(column.getBlock(y).equals(expected), "wrong base layer at " + y + " for " + bounds[0]);
            }
            for (Heightmap.Types type : Heightmap.Types.values()) {
                int expected = height.getMinBuildHeight();
                for (int y = height.getMaxBuildHeight() - 1; y >= height.getMinBuildHeight(); y--) {
                    if (type.isOpaque().test(column.getBlock(y))) {
                        expected = y + 1;
                        break;
                    }
                }
                check(Level0BaseColumn.firstFreeHeight(column, type, height) == expected,
                        "height predicate/clipping mismatch: " + type);
            }
        }
        LevelHeightAccessor normal = LevelHeightAccessor.create(0, 256);
        NoiseColumn column = Level0BaseColumn.create(normal, palette, cap);
        check(Level0BaseColumn.firstFreeHeight(column, Heightmap.Types.WORLD_SURFACE_WG, normal) == CAP_Y + 1,
                "base height must be first free Y, not cap Y");
        // NoiseColumn is mutable: callers must never share the returned array/column.
        column.setBlock(FLOOR_Y, Blocks.AIR.defaultBlockState());
        check(Level0BaseColumn.create(normal, palette, cap).getBlock(FLOOR_Y).equals(palette.floor()),
                "base columns must not share mutable storage");
        NoiseColumn nonSolid = Level0BaseColumn.create(normal,
                new LevelPalettes.LevelPalette(Blocks.WATER.defaultBlockState(),
                        Blocks.AIR.defaultBlockState(), Blocks.AIR.defaultBlockState()), Blocks.AIR.defaultBlockState());
        check(Level0BaseColumn.firstFreeHeight(nonSolid, Heightmap.Types.WORLD_SURFACE, normal) == FLOOR_Y + 1,
                "WORLD_SURFACE should see water");
        check(Level0BaseColumn.firstFreeHeight(nonSolid, Heightmap.Types.OCEAN_FLOOR, normal) == 0,
                "OCEAN_FLOOR should ignore water");
        System.out.println("Level0BaseColumnTest: PASS");
    }

    private static BlockState expected(int y, LevelHeightAccessor height,
                                       LevelPalettes.LevelPalette palette, BlockState cap) {
        if (y < height.getMinBuildHeight() || y >= height.getMaxBuildHeight()
                || y < BOTTOM_CAP_Y || y > CAP_Y) return Blocks.AIR.defaultBlockState();
        if (y == BOTTOM_CAP_Y || y == UNDER_FLOOR_Y || y == CAP_Y) return cap;
        if (y == FLOOR_Y) return palette.floor();
        if (y == CEIL_Y) return palette.ceiling();
        return palette.wall();
    }
}

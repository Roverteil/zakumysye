package com.example.backrooms.world.gen;

import com.example.backrooms.world.gen.level0.Level0Constants;
import net.minecraft.world.level.ChunkPos;

/**
 * Level 0 grid: each 32x32 cell defines a room ID.
 * Generation and regen use the same formulas; a prefab can extend beyond its cell.
 */
public class Level0Layout {
    /** Room ID by cell. Unique within a dimension, like SavedData. */
    public static String roomId(int ccx, int ccz) {
        return "c_" + ccx + "_" + ccz;
    }

    public static boolean isSpawnCell(int ccx, int ccz) {
        return Math.max(Math.abs(ccx), Math.abs(ccz)) <= Level0Constants.SPAWN_STABLE_CELLS;
    }

    /** A 32-block cell aligns with the chunk grid and spans exactly 2x2 chunks. */
    public static long[] chunksForCell(int ccx, int ccz) {
        int baseChunkX = (ccx * Level0Constants.CELL) >> 4;
        int baseChunkZ = (ccz * Level0Constants.CELL) >> 4;
        return new long[]{
                ChunkPos.asLong(baseChunkX, baseChunkZ),
                ChunkPos.asLong(baseChunkX + 1, baseChunkZ),
                ChunkPos.asLong(baseChunkX, baseChunkZ + 1),
                ChunkPos.asLong(baseChunkX + 1, baseChunkZ + 1)
        };
    }

    /** Returns the cell that contains the block. */
    public static int cellOf(int blockCoord) {
        return Math.floorDiv(blockCoord, Level0Constants.CELL);
    }
}

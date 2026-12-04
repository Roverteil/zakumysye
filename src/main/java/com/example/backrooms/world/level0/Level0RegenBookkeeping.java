package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.level0.Level0Constants;
import net.minecraft.world.level.ChunkPos;

/** Keep full-interior versions separate from partial connector/post-pass work. */
final class Level0RegenBookkeeping {
    private Level0RegenBookkeeping() {
    }

    static boolean ownerSlice(int chunkX, int chunkZ, int cellX, int cellZ) {
        return Level0RegenGeometry.cellIntersectsChunk(cellX, cellZ, Level0Constants.CELL, chunkX, chunkZ);
    }

    static void completed(Level0SaveData data, int chunkX, int chunkZ, int cellX, int cellZ,
                          int oldPhase, int newPhase) {
        if (!ownerSlice(chunkX, chunkZ, cellX, cellZ)) {
            return;
        }
        long chunk = ChunkPos.asLong(chunkX, chunkZ);
        String target = Level0Layout.roomId(cellX, cellZ);
        // A slice with another old phase needs that phase's reset footprint/top.
        // Never mark a partially repaired older (or already newer) slice current.
        if (data.getCarvedPhase(chunk, target) == oldPhase) {
            data.setCarvedPhase(chunk, target, newPhase);
        }
    }
}

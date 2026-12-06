package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.LevelPalettes;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.example.backrooms.world.gen.level0.Level0Constants.*;

final class Level0DependencyRegen {
    static Map<Long, Map<Integer, Level0DependencyPatch.Change>> plan(
            ServerLevel level, long seed, String style, Rect impact,
            Function<String, Integer> oldPhases, Function<String, Integer> phases,
            Level0PrefabSlices before, Level0PrefabSlices after) {
        var templates = level.getStructureManager();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var oldRenderer = new Level0ChunkGenerator.DependencyRenderer(templates, seed, style, oldPhases, before);
        var nextRenderer = new Level0ChunkGenerator.DependencyRenderer(templates, seed, style, phases, after);
        var wall = LevelPalettes.get(style).wall();
        var trim = Level0ChunkGenerator.doorTrim(style);
        var result = new HashMap<Long, Map<Integer, Level0DependencyPatch.Change>>();
        Rect bounds = candidates(impact);
        for (int cx = Math.floorDiv(bounds.x0(), 16); cx <= Math.floorDiv(bounds.x1() - 1, 16); cx++) {
            for (int cz = Math.floorDiv(bounds.z0(), 16); cz <= Math.floorDiv(bounds.z1() - 1, 16); cz++) {
                var cp = new ChunkPos(cx, cz);
                var owner = Level0SliceRegen.owner(cp);
                if (Level0Layout.isSpawnCell(owner.x(), owner.z())) continue;
                Rect rect = Rect.chunk(cp);
                var oldInput = oldRenderer.prepare(rect);
                var nextInput = nextRenderer.prepare(rect);
                if (oldInput.sameAs(nextInput, seed)) continue;
                var old = new ProtoChunk(cp, UpgradeData.EMPTY, level, biomes, null);
                var next = new ProtoChunk(cp, UpgradeData.EMPTY, level, biomes, null);
                var oldBacked = oldRenderer.render(old, oldInput);
                var nextBacked = nextRenderer.render(next, nextInput);
                var oldSlices = oldInput.slices();
                var nextSlices = nextInput.slices();
                var delta = new HashMap<Integer, Level0DependencyPatch.Change>();
                var pos = new BlockPos.MutableBlockPos();
                for (int x = rect.x0(); x < rect.x1(); x++) {
                    for (int z = rect.z0(); z < rect.z1(); z++) {
                        if (covered(oldSlices, x, z) || covered(nextSlices, x, z)) continue;
                        if (doorHeightOnly(x, z, oldBacked, next, wall, trim)
                                || doorHeightOnly(x, z, nextBacked, old, wall, trim)) continue;
                        for (int y = FLOOR_Y; y <= CEIL_Y; y++) {
                            pos.set(x, y, z);
                            var a = old.getBlockState(pos);
                            var b = next.getBlockState(pos);
                            if (!a.equals(b)) {
                                delta.put(Level0DependencyPatch.key(pos), new Level0DependencyPatch.Change(a, b));
                            }
                        }
                    }
                }
                if (!delta.isEmpty()) result.put(cp.toLong(), delta);
            }
        }
        return result;
    }

    static Rect candidates(Rect impact) {
        // Reverse reach: doorway span, 2x2 column domain and source halo, then
        // the adjacent hall endpoint and the sideways fit/snap query.
        var config = BackroomsConfig.current();
        return impact.expanded(5 * CELL + Level0PrefabSlices.reach()
                + Math.min(config.hallMaxExt, 12) + config.snapReach + 4);
    }

    private static boolean covered(List<Level0PrefabSlices.Slice> slices, int x, int z) {
        for (var slice : slices) if (slice.writes().contains(x, z)) return true;
        return false;
    }

    private static boolean doorHeightOnly(int x, int z, List<Level0ChunkGenerator.DoorWallColumn> backed,
                                          ProtoChunk other, net.minecraft.world.level.block.state.BlockState wall,
                                          net.minecraft.world.level.block.state.BlockState trim) {
        for (var column : backed) {
            if (column.x() == x && column.z() == z
                    && Level0DoorWallRepair.matchesLowWall(other, column, wall, trim)) return true;
        }
        return false;
    }

    private Level0DependencyRegen() {
    }
}

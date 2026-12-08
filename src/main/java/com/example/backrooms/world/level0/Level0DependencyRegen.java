package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.LevelPalettes;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.example.backrooms.world.gen.level0.Level0Constants.*;

final class Level0DependencyRegen {
    record WallChange(Level0ChunkGenerator.DoorWallPlan after,
                      List<Level0ChunkGenerator.DoorWallColumn> restore,
                      List<Level0ChunkGenerator.DoorWallColumn> lower) {
    }

    static final class Planner {
        private final ServerLevel level;
        private final long seed;
        private final Level0ChunkGenerator.DependencyRenderer oldRenderer, nextRenderer;
        private final BlockState wall, trim;
        private final Registry<Biome> biomes;
        private final Rect wallBounds;
        private final int minZ, maxX, maxZ;
        private int x, z;
        final Map<Long, Map<Integer, Level0DependencyPatch.Change>> dependents = new HashMap<>();
        final Map<Long, WallChange> walls = new LinkedHashMap<>();

        Planner(ServerLevel level, long seed, String style, Rect impact, Rect wallBounds,
                Level0ChunkGenerator.DependencyRenderer oldRenderer,
                Level0ChunkGenerator.DependencyRenderer nextRenderer) {
            this.level = level;
            this.seed = seed;
            this.oldRenderer = oldRenderer;
            this.nextRenderer = nextRenderer;
            this.wallBounds = wallBounds;
            wall = LevelPalettes.get(style).wall();
            trim = Level0ChunkGenerator.doorTrim(style);
            biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
            Rect bounds = candidates(impact);
            x = Math.floorDiv(bounds.x0(), 16);
            z = minZ = Math.floorDiv(bounds.z0(), 16);
            maxX = Math.floorDiv(bounds.x1() - 1, 16);
            maxZ = Math.floorDiv(bounds.z1() - 1, 16);
        }

        boolean complete() {
            return x > maxX;
        }

        void prepareLoadedWalls() {
            if (wallBounds == null) return;
            for (int cx = Math.floorDiv(wallBounds.x0(), 16); cx <= Math.floorDiv(wallBounds.x1() - 1, 16); cx++) {
                for (int cz = Math.floorDiv(wallBounds.z0(), 16); cz <= Math.floorDiv(wallBounds.z1() - 1, 16); cz++) {
                    if (!(level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
                    var cp = chunk.getPos();
                    var owner = Level0SliceRegen.owner(cp);
                    if (Level0Layout.isSpawnCell(owner.x(), owner.z())) continue;
                    var rect = Rect.chunk(cp);
                    planWall(cp.toLong(), oldRenderer.prepare(rect), nextRenderer.prepare(rect));
                }
            }
        }

        private void planWall(long key, Level0ChunkGenerator.RenderInputs beforeInput,
                              Level0ChunkGenerator.RenderInputs afterInput) {
            var after = nextRenderer.doorWalls(afterInput);
            if (after.backed().isEmpty() && after.low().isEmpty()) return;
            var before = oldRenderer.doorWalls(beforeInput);
            var restore = Level0DoorWallRepair.changedBacking(before, after);
            var lower = Level0DoorWallRepair.newlyClear(before, after);
            if (!restore.isEmpty() || !lower.isEmpty()) walls.put(key, new WallChange(after, restore, lower));
        }

        void step() {
            var cp = new ChunkPos(x, z);
            if (++z > maxZ) {
                z = minZ;
                x++;
            }
            var owner = Level0SliceRegen.owner(cp);
            if (Level0Layout.isSpawnCell(owner.x(), owner.z())) return;
            Rect rect = Rect.chunk(cp);
            var oldInput = oldRenderer.prepare(rect);
            var nextInput = nextRenderer.prepare(rect);
            if (oldInput.sameAs(nextInput, seed)) return;
            if (wallBounds != null && wallBounds.intersects(rect) && !walls.containsKey(cp.toLong())) {
                planWall(cp.toLong(), oldInput, nextInput);
            }
            var old = new ProtoChunk(cp, UpgradeData.EMPTY, level, biomes, null);
            var next = new ProtoChunk(cp, UpgradeData.EMPTY, level, biomes, null);
            var oldBacked = oldRenderer.render(old, oldInput);
            var nextBacked = nextRenderer.render(next, nextInput);
            var oldSlices = oldInput.slices();
            var nextSlices = nextInput.slices();
            var delta = new HashMap<Integer, Level0DependencyPatch.Change>();
            var pos = new BlockPos.MutableBlockPos();
            for (int wx = rect.x0(); wx < rect.x1(); wx++) {
                for (int wz = rect.z0(); wz < rect.z1(); wz++) {
                    if (covered(oldSlices, wx, wz) || covered(nextSlices, wx, wz)) continue;
                    if (doorHeightOnly(wx, wz, oldBacked, next, wall, trim)
                            || doorHeightOnly(wx, wz, nextBacked, old, wall, trim)) continue;
                    for (int y = FLOOR_Y; y <= CEIL_Y; y++) {
                        pos.set(wx, y, wz);
                        var a = old.getBlockState(pos);
                        var b = next.getBlockState(pos);
                        if (!a.equals(b)) {
                            delta.put(Level0DependencyPatch.key(pos), new Level0DependencyPatch.Change(a, b));
                        }
                    }
                }
            }
            if (!delta.isEmpty()) dependents.put(cp.toLong(), delta);
        }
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

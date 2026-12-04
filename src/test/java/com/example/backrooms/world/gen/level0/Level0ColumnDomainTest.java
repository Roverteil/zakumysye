package com.example.backrooms.world.gen.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.config.PrefabManifest;
import com.example.backrooms.config.YamlMini;
import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.gen.level0.Level0Columns.ColumnComponent;
import com.example.backrooms.world.gen.level0.Level0Columns.Domain;
import com.example.backrooms.world.gen.level0.Level0Columns.HallBody;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;
import static com.example.backrooms.world.gen.level0.Level0Constants.CELL;
import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MAX_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MIN_Y;

public final class Level0ColumnDomainTest {
    private static final long SEED = 4;
    private static final Function<String, Integer> ZERO = id -> 0;

    public static void main(String[] args) throws IOException {
        GenerationTestSupport.bootstrap();
        var structures = read("structures.yml");
        BackroomsConfig.bind(LevelConfig.fromMap(read("level0.yml"), "level0"));
        BackroomsConfig.bindManifest(PrefabManifest.fromRoots(structures, structures, "level0", true));
        try {
            seedUsesCanonicalEdgeOnce();
            check(Domain.ofCell(-1, -3).equals(new Domain(-2, -4)), "Negative domain must align by floor");
            var west = verifyDomain(8, 0, ZERO);
            var east = verifyDomain(10, 0, ZERO);
            check(west.containsKey(new BlockPos(295, WALL_MIN_Y, 30)), "Reproducer hall lost all expected columns");
            for (int z : new int[]{28, 29}) {
                check(!west.containsKey(new BlockPos(319, WALL_MIN_Y, z))
                        && !east.containsKey(new BlockPos(320, WALL_MIN_Y, z)), "Old truncated foot survives");
            }
            verifyDomain(-2, -4, id -> id.equals("c_-1_-3") ? 1 : 0);
            checkCrossChunkFeet();
        } finally {
            BackroomsConfig.unbind();
        }
        System.out.println("Level0ColumnDomainTest: PASS");
    }

    private static Map<String, Object> read(String file) throws IOException {
        String path = "backrooms_config_defaults/levels/level0/" + file;
        try (var stream = Level0ColumnDomainTest.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing " + path);
            return YamlMini.read(new String(stream.readAllBytes(), StandardCharsets.UTF_8), path);
        }
    }

    private static void seedUsesCanonicalEdgeOnce() {
        HallBody a = half(8, 0, 0), b = half(9, 2, 0), changed = half(8, 0, 1);
        long seed = Level0Columns.columnCompSeed(SEED, List.of(a), 500);
        check(seed == Level0Columns.columnCompSeed(SEED, List.of(a, b), 500), "Facing halves changed hall seed");
        check(seed != Level0Columns.columnCompSeed(SEED, List.of(), 500), "Facing halves canceled the edge");
        check(seed != Level0Columns.columnCompSeed(SEED, List.of(changed), 500), "Endpoint phase did not affect seed");
    }

    private static HallBody half(int srcX, int dir, int phaseB) {
        return new HallBody(srcX, 1, dir, 10, 8, 1, 9, 1, 10, 0, phaseB,
                true, 280, 300, 30, 35, null, List.of(), List.of());
    }

    private static Map<BlockPos, Integer> verifyDomain(int x, int z, Function<String, Integer> phases) {
        Domain domain = Domain.ofCell(x, z);
        var expected = footprintMap(domain, plan(x, z, phases));
        for (int dx = 0; dx < 2; dx++) {
            for (int dz = 0; dz < 2; dz++) {
                var fromOtherCell = footprintMap(domain, plan(domain.cellX() + dx, domain.cellZ() + dz, phases));
                check(expected.equals(fromOtherCell), "Domain plan depends on the requesting cell: " + domain);
            }
        }
        return expected;
    }

    private static Map<BlockPos, Integer> footprintMap(Domain domain, List<ColumnComponent> components) {
        Map<BlockPos, Integer> blocks = new HashMap<>();
        var bounds = domain.bounds();
        for (var c : components) {
            check(bounds.contains(c.x0, c.z0) && bounds.contains(c.x1, c.z1), "Component crosses domain limit");
            for (int i = 0; i < c.rows.size(); i++) {
                var row = c.rows.get(i);
                for (int j = 0; j < i; j++) {
                    var earlier = c.rows.get(j);
                    check(row.qLat + row.foot <= earlier.qLat || earlier.qLat + earlier.foot <= row.qLat,
                            "Row reused an occupied band");
                }
                for (var f : row.feet) {
                    for (int x = f[0]; x < f[0] + row.foot; x++) {
                        for (int z = f[1]; z < f[1] + row.foot; z++) {
                            check(bounds.contains(x, z), "Foot is clipped by domain limit");
                            check(blocks.put(new BlockPos(x, WALL_MIN_Y, z), row.foot) == null,
                                    "Feet overlap after jitter");
                        }
                    }
                }
            }
        }
        return blocks;
    }

    private static List<ColumnComponent> plan(int x, int z, Function<String, Integer> phases) {
        List<ColumnComponent> result = new ArrayList<>();
        new Level0PrefabSlices(SEED, phases, prefab -> true)
                .run(() -> result.addAll(Level0Columns.planColumnDomain(SEED, x, z, phases)));
        return result;
    }

    private static void checkCrossChunkFeet() {
        Registry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        Registry.register(biomes, Biomes.PLAINS, new Biome.BiomeBuilder().hasPrecipitation(false)
                .temperature(0.5f).downfall(0.0f)
                .specialEffects(new BiomeSpecialEffects.Builder()
                        .fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build())
                .mobSpawnSettings(MobSpawnSettings.EMPTY).generationSettings(BiomeGenerationSettings.EMPTY).build());
        checkCrossChunkFoot(biomes, new Domain(-8, -6), new int[]{-210, -165}, 3);
        checkCrossChunkFoot(biomes, new Domain(2, -4), new int[]{120, -81}, 2);
    }

    private static void checkCrossChunkFoot(Registry<Biome> biomes, Domain domain, int[] foot, int size) {
        var points = verifyDomain(domain.cellX(), domain.cellZ(), ZERO);
        check(points.getOrDefault(new BlockPos(foot[0], WALL_MIN_Y, foot[1]), 0) == size, "Fixture foot moved");
        ChunkPos first = new ChunkPos(new BlockPos(foot[0], 0, foot[1]));
        ChunkPos last = new ChunkPos(new BlockPos(foot[0] + size - 1, 0, foot[1] + size - 1));
        check(!first.equals(last), "Fixture foot does not cross the chunk boundary");
        assertPlacedFoot(biomes, first, last, foot, size, domain);
        assertPlacedFoot(biomes, last, first, foot, size, domain);
    }

    private static void assertPlacedFoot(Registry<Biome> biomes, ChunkPos first, ChunkPos last,
                                         int[] foot, int size, Domain domain) {
        BlockState wall = Blocks.STONE.defaultBlockState(), trim = Blocks.GOLD_BLOCK.defaultBlockState();
        int stepX = first.x <= last.x ? 1 : -1;
        int stepZ = first.z <= last.z ? 1 : -1;
        Map<ChunkPos, RecordingChunk> chunks = new HashMap<>();
        for (int cx = first.x; cx != last.x + stepX; cx += stepX) {
            for (int cz = first.z; cz != last.z + stepZ; cz += stepZ) {
                ChunkPos pos = new ChunkPos(cx, cz);
                var chunk = new RecordingChunk(pos, biomes);
                var plan = plan(Math.floorDiv(pos.getMinBlockX(), CELL), Math.floorDiv(pos.getMinBlockZ(), CELL), ZERO);
                check(Domain.ofCell(Math.floorDiv(pos.getMinBlockX(), CELL), Math.floorDiv(pos.getMinBlockZ(), CELL))
                        .equals(domain), "Crossing foot must stay in the same domain");
                Level0Columns.placeColumnSlice(chunk, pos.getMinBlockX(), pos.getMinBlockZ(), SEED, plan, wall, trim);
                chunks.put(pos, chunk);
            }
        }
        BlockState base = null;
        for (int x = foot[0]; x < foot[0] + size; x++) {
            for (int z = foot[1]; z < foot[1] + size; z++) {
                BlockPos pos = new BlockPos(x, WALL_MIN_Y, z);
                var chunk = chunks.get(new ChunkPos(pos));
                if (base == null) base = chunk.getBlockState(pos);
                check(base == wall || base == trim, "Missing column base");
                check(chunk.getBlockState(pos) == base, "Trim changes across chunk boundary");
                for (int y = WALL_MIN_Y + 1; y <= WALL_MAX_Y; y++) {
                    check(chunk.getBlockState(pos.atY(y)) == wall, "Missing column block across chunk boundary");
                }
            }
        }
    }

    private static final class RecordingChunk extends ProtoChunk {
        RecordingChunk(ChunkPos pos, Registry<Biome> biomes) {
            super(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(0, 256), biomes, null);
        }

        @Override
        public BlockState setBlockState(BlockPos pos, BlockState state, boolean moving) {
            check(getPos().equals(new ChunkPos(pos)), "Column tried to write into a foreign chunk");
            return super.setBlockState(pos, state, moving);
        }
    }
}

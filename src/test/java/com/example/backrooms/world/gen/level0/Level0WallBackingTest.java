package com.example.backrooms.world.gen.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.config.PrefabManifest;
import com.example.backrooms.config.YamlMini;
import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.PrefabRooms;
import com.example.backrooms.world.gen.level0.Level0Columns.ColumnComponent;
import com.example.backrooms.world.gen.level0.Level0Columns.ColumnRow;
import com.example.backrooms.world.gen.level0.Level0Connectors.Connector;
import com.example.backrooms.world.gen.level0.Level0Connectors.Opening;
import com.example.backrooms.world.gen.level0.Level0Partitions.PartitionLayout;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Slice;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;
import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MAX_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MIN_Y;

public final class Level0WallBackingTest {
    public static void main(String[] args) throws IOException {
        GenerationTestSupport.bootstrap();
        Registry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        Registry.register(biomes, Biomes.PLAINS, new Biome.BiomeBuilder().hasPrecipitation(false)
                .temperature(0.5f).downfall(0).specialEffects(new BiomeSpecialEffects.Builder()
                        .fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build())
                .mobSpawnSettings(MobSpawnSettings.EMPTY).generationSettings(BiomeGenerationSettings.EMPTY).build());
        var structures = read("structures.yml");
        BackroomsConfig.bindManifest(PrefabManifest.fromRoots(structures, structures, "level0", true));
        BackroomsConfig.bind(LevelConfig.fromMap(read("level0.yml"), "level0"));
        try {
            seedTwoAcrossChunkBoundary(biomes);
            backingUsesFullWallsAndPassages();
            connectorHaloRespectsSourceAndPrefabOwnership();
            columnOverlayRespectsPrefabFootprint();
            phasedColumnFootBacksDoorFlank();
            doorWritesStayLocalAndRequireIntactWall(biomes);
            doorFlanksStopAcrossChunkBoundary(biomes);
        } finally {
            BackroomsConfig.unbind();
        }
        System.out.println("Level0WallBackingTest: PASS");
    }

    private static void seedTwoAcrossChunkBoundary(Registry<Biome> biomes) {
        int[] room = Level0CellMath.roomRectOf(2L, 0, 0, 0);
        check(Arrays.equals(room, new int[]{1, 1, 31, 31}), "Seed 2 room fixture moved");
        var layout = Level0Partitions.computePartitions(2L, 0, 0, 0, room[0], room[1], room[2], room[3]);
        check(layout != null && layout.lows.stream().anyMatch(a -> Arrays.equals(a, new int[]{1, 16, 7, 11, 33})),
                "Seed 2 lowered strip fixture moved");
        ProtoChunk eastFirst = applyInOrder(biomes, layout, 1, 0);
        ProtoChunk westFirst = applyInOrder(biomes, layout, 0, 1);
        for (int z = 7; z <= 11; z++) {
            for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                var pos = new BlockPos(16, y, z);
                var state = eastFirst.getBlockState(pos);
                check(state.equals(westFirst.getBlockState(pos)), "Partition changed with chunk order at " + pos);
                check(state.isAir() == (y > 33), "Wrong lowered strip state at " + pos);
            }
        }
    }

    private static ProtoChunk applyInOrder(Registry<Biome> biomes, PartitionLayout layout, int first, int second) {
        var wall = Blocks.STONE.defaultBlockState();
        var decor = Blocks.GOLD_BLOCK.defaultBlockState();
        var west = new RecordingChunk(0, biomes);
        var east = new RecordingChunk(1, biomes);
        var chunks = new ProtoChunk[]{west, east};
        for (int index : new int[]{first, second}) {
            var chunk = chunks[index];
            for (int x = index * 16; x < (index + 1) * 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                        boolean inRoom = x >= layout.rx0 && x < layout.rx1 && z >= layout.rz0 && z < layout.rz1;
                        chunk.setBlockState(new BlockPos(x, y, z), inRoom ? Blocks.AIR.defaultBlockState() : wall, false);
                    }
                }
            }
            if (index == 1) {
                for (int z = 7; z <= 11; z++) {
                    if (first == 1) fillColumn(west, 15, z, wall);
                    check(west.getBlockState(new BlockPos(15, WALL_MAX_Y, z)).isAir() == (first == 0),
                            "Neighbor fixture must differ between carving orders");
                }
            }
            Level0Partitions.applyPartitions(chunk, index * 16, 0, layout, wall, decor);
        }
        return east;
    }

    private static void backingUsesFullWallsAndPassages() {
        var layout = new PartitionLayout(new int[]{15, 16}, new int[0],
                List.of(new int[]{1, 15, 8, 8}), List.of(), List.of(), 1, 1, 30, 30);
        check(Level0Partitions.hasFullBacking(layout::fullBeforeLowering, false, 16, 7),
                "An adjacent full partition must block lowering");
        check(!Level0Partitions.hasFullBacking(layout::fullBeforeLowering, false, 16, 8),
                "A full-height passage must clear backing");
        check(Level0Partitions.hasFullBacking(layout::fullBeforeLowering, false, 1, 8),
                "The solid room perimeter must count as backing");
    }

    private static void connectorHaloRespectsSourceAndPrefabOwnership() {
        var halo = new Level0WallBacking(new Rect(15, -1, 33, 17));
        var owner = new Owner(2, 0);
        var prefab = new Slice(owner, 0, PrefabRooms.all().iterator().next(), Rotation.NONE,
                new Rect(31, 6, 32, 7), true);
        var opening = new Opening(new Rect(15, 6, 33, 7), true);
        halo.carve(new Connector(new Owner(0, 0), 0, 6, 0, List.of(opening), null), List.of(prefab));
        check(!halo.isFull(15, 6) && !halo.isFull(32, 6), "A connector did not clear the halo");
        check(halo.isFull(31, 6), "Foreign connector cleared protected backing");
        halo.carve(new Connector(owner, 2, 6, 0, List.of(opening), null), List.of(prefab));
        check(halo.isFull(31, 6), "A far connector was allowed beyond its source window");
        halo.carve(new Connector(new Owner(1, 0), 2, 6, 0, List.of(opening), null),
                List.of(new Slice(new Owner(1, 0), 0, prefab.prefab(), Rotation.NONE, prefab.footprint(), true)));
        check(!halo.isFull(31, 6), "Owning connector could not open the prefab wall");
    }

    private static void columnOverlayRespectsPrefabFootprint() {
        Rect bounds = new Rect(-2, 0, 1, 3);
        var backing = new Level0WallBacking(bounds);
        backing.fill(bounds, WALL_MIN_Y, WALL_MAX_Y, true);
        backing.fill(new Rect(-1, 1, 0, 2), WALL_MIN_Y, WALL_MAX_Y, false);
        var prefab = new Slice(new Owner(0, 0), 0, PrefabRooms.all().iterator().next(), Rotation.NONE,
                new Rect(0, 0, 1, 1), true);
        var row = new ColumnRow(true, 0, 2, 1, List.of(new int[]{-1, 0}));
        var component = new ColumnComponent(List.of(), -1, 0, 0, 1, null, List.of(row));
        backing.overlayColumns(List.of(component), List.of(prefab));
        check(!backing.isFull(0, 0), "Column overlay covered a protected prefab footprint");
        check(backing.isFull(-1, 0) && backing.isFull(0, 1), "Column overlay did not cover its full footprint");
        check(!backing.isUncoveredFullWall(-1, 0) && !backing.isUncoveredFullWall(-1, 1),
                "A column foot must not become a doorway repair candidate, even on an already solid block");
    }

    private static void phasedColumnFootBacksDoorFlank() {
        long seed = -5708667380350497978L;
        Rect chunk = Rect.chunk(new ChunkPos(-4, 11));
        var before = phasedDoorWallPlan(seed, chunk, 0);
        var after = phasedDoorWallPlan(seed, chunk, 1);
        var column = before.backed().stream().filter(c -> c.x() == -62 && c.z() == 176)
                .findFirst().orElseThrow(() -> new AssertionError("Expected the phase 0 column foot to back the flank"));
        check(!before.low().contains(column) && !after.backed().contains(column) && after.low().contains(column),
                "Moving the column foot did not change the doorway flank from backed to low");
        var west = new BlockPos(-63, WALL_MIN_Y, 176);
        var east = new BlockPos(-61, WALL_MIN_Y, 176);
        check(before.supports().get(column).equals(List.of(west)), "Wrong planned first blocking side");
        check(after.clearance().get(column).equals(List.of(west, east)), "Wrong clearance prefix for the low wall");
    }

    private static Level0ChunkGenerator.DoorWallPlan phasedDoorWallPlan(long seed, Rect chunk, int phase) {
        Function<String, Integer> phases = room -> switch (room) {
            case "c_-3_6", "c_-3_4", "c_-2_4" -> 1;
            case "c_-3_5" -> phase;
            default -> 0;
        };
        var plan = new Level0PrefabSlices(seed, phases, prefab -> false);
        return Level0ChunkGenerator.doorWallPlan(null, seed, phases, plan, chunk);
    }

    private static void doorWritesStayLocalAndRequireIntactWall(Registry<Biome> biomes) {
        var config = Map.<String, Object>of("rooms", Map.of("partitions",
                Map.of("enabled", true, "neckLowP", 1.0, "neckDecorP", 0.0)));
        BackroomsConfig.bind(LevelConfig.fromMap(config, "level0"));
        var wall = Blocks.STONE.defaultBlockState();
        var other = Blocks.GOLD_BLOCK.defaultBlockState();
        var chunk = new RecordingChunk(1, biomes);
        for (int z = 4; z <= 14; z++) fillColumn(chunk, 16, z, wall);
        var halo = new Level0WallBacking(new Rect(15, -1, 33, 17));
        halo.fill(new Rect(15, 4, 18, 15), WALL_MIN_Y, WALL_MAX_Y, true);
        halo.fill(new Rect(15, 6, 16, 7), WALL_MIN_Y, WALL_MAX_Y, false);
        fillColumn(chunk, 16, 10, other);
        fillColumn(chunk, 16, 14, other);
        Level0BlockOps.limitWrites((x, z) -> z != 12, () -> Level0Partitions.dressDoorFlanks(
                chunk, 16, 0, wall, other, 16, 7, 9, 4, 14, false,
                RandomSource.create(3L), RandomSource.create(1L), halo::isFull));
        check(chunk.getBlockState(new BlockPos(16, WALL_MAX_Y, 6)).equals(wall), "Solid backing was lowered");
        check(chunk.getBlockState(new BlockPos(16, WALL_MAX_Y, 5)).equals(wall), "Low flank resumed after backing");
        check(chunk.getBlockState(new BlockPos(16, WALL_MAX_Y, 10)).equals(other), "A non-wall flank was lowered");
        check(chunk.getBlockState(new BlockPos(16, WALL_MAX_Y, 12)).equals(wall), "Regen mask was bypassed");
        check(chunk.getBlockState(new BlockPos(16, WALL_MAX_Y, 11)).isAir(), "The other flank was not lowered");
        check(chunk.getBlockState(new BlockPos(16, WALL_MAX_Y, 13)).isAir(), "Write mask stopped the planned flank");
    }

    private static void doorFlanksStopAcrossChunkBoundary(Registry<Biome> biomes) {
        var wall = Blocks.STONE.defaultBlockState();
        for (boolean eastbound : new boolean[]{true, false}) {
            int solidX = eastbound ? 13 : 19;
            int openA = eastbound ? 7 : 22, openB = openA + 2;
            int spanStart = eastbound ? openA : 0, spanEnd = eastbound ? 31 : openB;
            var halo = new Level0WallBacking(new Rect(0, 5, 32, 8));
            halo.fill(new Rect(0, 5, 32, 8), WALL_MIN_Y, WALL_MAX_Y, true);
            halo.fill(new Rect(solidX, 5, solidX + 1, 6), WALL_MIN_Y, WALL_MAX_Y, false);
            for (int first : new int[]{0, 1}) {
                var chunks = new ProtoChunk[]{new RecordingChunk(0, biomes), new RecordingChunk(1, biomes)};
                for (int chunkX : new int[]{first, 1 - first}) {
                    var chunk = chunks[chunkX];
                    for (int x = chunkX * 16; x < (chunkX + 1) * 16; x++) fillColumn(chunk, x, 6, wall);
                    Level0Partitions.dressDoorFlanks(chunk, chunkX * 16, 0, wall, wall, 6,
                            openA, openB, spanStart, spanEnd, true,
                            RandomSource.create(4L), RandomSource.create(0L), halo::isFull);
                }
                for (int x = 0; x < 32; x++) {
                    boolean low = eastbound ? x > openB && x < solidX : x < openA && x > solidX;
                    check(chunks[x / 16].getBlockState(new BlockPos(x, WALL_MAX_Y, 6)).isAir() == low,
                            "Wrong flank at x=" + x + " (eastbound=" + eastbound + ", first chunk=" + first + ")");
                }
            }
        }
    }

    private static void fillColumn(ProtoChunk chunk, int x, int z, BlockState state) {
        for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) chunk.setBlockState(new BlockPos(x, y, z), state, false);
    }

    private static Map<String, Object> read(String file) throws IOException {
        String path = "backrooms_config_defaults/levels/level0/" + file;
        try (var stream = Level0WallBackingTest.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing " + path);
            return YamlMini.read(new String(stream.readAllBytes(), StandardCharsets.UTF_8), path);
        }
    }

    private static final class RecordingChunk extends ProtoChunk {
        RecordingChunk(int x, Registry<Biome> biomes) {
            super(new ChunkPos(x, 0), UpgradeData.EMPTY, LevelHeightAccessor.create(0, 256), biomes, null);
        }

        @Override
        public BlockState setBlockState(BlockPos pos, BlockState state, boolean moving) {
            check(getPos().equals(new ChunkPos(pos)), "Backing test tried to write into a foreign chunk");
            return super.setBlockState(pos, state, moving);
        }
    }
}

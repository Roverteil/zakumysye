package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.config.PrefabManifest;
import com.example.backrooms.config.YamlMini;
import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.Level0ChunkGenerator.DoorWallColumn;
import com.example.backrooms.world.gen.Level0ChunkGenerator.DoorWallPlan;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.level0.Level0DoorWallRepair.Edit;
import com.example.backrooms.world.level0.Level0DoorWallRepair.Evidence;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;

public final class Level0DoorWallRepairTest {
    public static void main(String[] args) throws IOException {
        GenerationTestSupport.bootstrap();
        var structures = read("structures.yml");
        BackroomsConfig.bindManifest(PrefabManifest.fromRoots(structures, structures, "level0", true));
        BackroomsConfig.bind(LevelConfig.fromMap(read("level0.yml"), "level0"));
        try {
            runFixture();
            staleWallWithShiftedSupport();
            stampedFullWallCanBeLowered();
            preparedDoorEvidenceMatchesStandalone();
        } finally {
            BackroomsConfig.unbind();
        }
        System.out.println("Level0DoorWallRepairTest: PASS");
    }

    private static void preparedDoorEvidenceMatchesStandalone() {
        long seed = -5708667380350497978L;
        var known = Map.of("c_-3_4", 1, "c_-2_4", 1);
        for (int bump = 0; bump <= 2; bump++) {
            int phase = bump;
            Function<String, Integer> phases = id -> switch (id) {
                case "c_-3_6" -> phase >= 1 ? 1 : 0;
                case "c_-3_5" -> phase >= 2 ? 1 : 0;
                default -> known.getOrDefault(id, 0);
            };
            var planner = new Level0ChunkGenerator.DependencyRenderer(null, seed, "level0", phases,
                    new Level0PrefabSlices(seed, phases, prefab -> false));
            var independent = new Level0PrefabSlices(seed, phases, prefab -> false);
            for (int x = -7; x <= 2; x++) {
                for (int z = 7; z <= 15; z++) {
                    var rect = Rect.chunk(new ChunkPos(x, z));
                    var combined = planner.doorWalls(planner.prepare(rect));
                    var standalone = Level0ChunkGenerator.doorWallPlan(null, seed, phases, independent, rect);
                    check(combined.equals(standalone), "Combined planner changed door heights or evidence at " + rect);
                }
            }
        }
    }

    private static void runFixture() {
        long seed = -5708667380350497978L;
        var pos = new ChunkPos(-4, 10);
        var rect = Rect.chunk(pos);
        var west = new Level0PrefabSlices.Owner(-3, 5);
        check(Rect.cell(west).expanded(BackroomsConfig.current().regenResetMargin).contains(-63, 172)
                && !Rect.cell(west).expanded(BackroomsConfig.current().regenResetMargin).contains(-62, 172),
                "The old reset must stop before the dependent wall");
        Function<String, Integer> before = id -> 0;
        Function<String, Integer> after = id -> id.equals(west.id()) ? 1 : 0;
        var old = Level0ChunkGenerator.doorWallPlan(null, seed, before,
                new Level0PrefabSlices(seed, before, prefab -> false), rect);
        var next = Level0ChunkGenerator.doorWallPlan(null, seed, after,
                new Level0PrefabSlices(seed, after, prefab -> false), rect);
        var newlyBacked = Level0DoorWallRepair.changedBacking(old, next);
        for (int z = 171; z <= 175; z++) {
            var column = new DoorWallColumn(-62, z, 33);
            check(old.low().contains(column), "The old corridor was not low at " + z);
            check(newlyBacked.contains(column) == (z <= 173), "Wrong new wall target at " + z);
        }
        var added = new DoorWallColumn(-62, 172, 33);
        check(!Level0DoorWallRepair.intersectsTop(added,
                new net.minecraft.world.phys.AABB(-60.5, 33, 171.7, -59.9, 34.8, 172.3)), "Nearby player blocked the bump");
        check(Level0DoorWallRepair.intersectsTop(added,
                new net.minecraft.world.phys.AABB(-61.8, 34, 172.1, -61.2, 35.8, 172.7)), "Player in new wall was not protected");

        var chunk = protoChunk(pos);
        var wall = Blocks.STONE.defaultBlockState();
        var trim = Blocks.GOLD_BLOCK.defaultBlockState();
        for (int z = 171; z <= 175; z++) {
            chunk.setBlockState(new BlockPos(-62, 32, z), trim, false);
            chunk.setBlockState(new BlockPos(-62, 33, z), wall, false);
        }
        var replacement = new BlockPos(-62, 35, 171);
        chunk.setBlockState(replacement, Blocks.DIAMOND_BLOCK.defaultBlockState(), false);
        var changed = new ArrayList<BlockPos>();
        check(!Level0DoorWallRepair.matchesLowWall(chunk, new DoorWallColumn(-46, 172, 33), wall, trim),
                "A chunk must not adopt a neighboring column with the same local coordinates");
        for (var column : newlyBacked) {
            if (Level0DoorWallRepair.matchesLowWall(chunk, column, wall, trim)) {
                Level0DoorWallRepair.restore(chunk, column, wall, changed::add);
                check(!Level0DoorWallRepair.matchesLowWall(chunk, column, wall, trim), "Repair must be idempotent");
            }
        }
        check(changed.size() == 4 && changed.containsAll(List.of(new BlockPos(-62, 34, 172),
                new BlockPos(-62, 35, 172), new BlockPos(-62, 34, 173), new BlockPos(-62, 35, 173))),
                "Repair changed positions outside the two intact stale tops");
        check(chunk.getBlockState(replacement).is(Blocks.DIAMOND_BLOCK), "Repair touched a different block");
        for (int z = 171; z <= 175; z++) {
            check(chunk.getBlockState(new BlockPos(-62, 32, z)).equals(trim), "Repair overwrote the base trim");
            check(chunk.getBlockState(new BlockPos(-62, 34, z)).isAir() == (z != 172 && z != 173),
                    "Wrong final wall height at " + z);
        }
    }

    private static void staleWallWithShiftedSupport() {
        long seed = -5708667380350497978L;
        var pos = new ChunkPos(-4, 10);
        var rect = Rect.chunk(pos);
        var phases = Map.of("c_-3_4", 1, "c_-3_6", 1, "c_-2_4", 1);
        Function<String, Integer> before = id -> phases.getOrDefault(id, 0);
        Function<String, Integer> after = id -> id.equals("c_-3_5") ? 1 : before.apply(id);
        var old = Level0ChunkGenerator.doorWallPlan(null, seed, before,
                new Level0PrefabSlices(seed, before, prefab -> false), rect);
        var next = Level0ChunkGenerator.doorWallPlan(null, seed, after,
                new Level0PrefabSlices(seed, after, prefab -> false), rect);
        var reconsider = Level0DoorWallRepair.changedBacking(old, next);
        check(Level0DoorWallRepair.changedBacking(old, old).isEmpty(), "Unchanged backing was reconsidered");

        var wall = Blocks.STONE.defaultBlockState();
        var trim = Blocks.GOLD_BLOCK.defaultBlockState();
        var chunk = protoChunk(pos);
        for (int z = 171; z <= 175; z++) {
            var column = new DoorWallColumn(-62, z, 33);
            check(old.backed().contains(column) && next.backed().contains(column),
                    "This fixture must be full in both plans at " + z);
            check(old.supports().get(column).equals(List.of(new BlockPos(-63, 32, 176)))
                    && next.supports().get(column).equals(List.of(new BlockPos(-63, 32, 175))),
                    "Wrong first support at " + z);
            check(reconsider.contains(column), "The shifted support did not reconsider the stale wall at " + z);
            chunk.setBlockState(new BlockPos(-62, 32, z), trim, false);
            chunk.setBlockState(new BlockPos(-62, 33, z), wall, false);
            check(Level0DoorWallRepair.matchesLowWall(chunk, column, wall, trim),
                    "A stale but intact low profile was not recognized");
            var edit = new Edit(column, true, next.supports().get(column));
            check(Level0DoorWallRepair.evidence(edit, ignored -> false) == Evidence.BLOCKED,
                    "The plan alone cannot supply new backing");
            check(Level0DoorWallRepair.evidence(edit, side -> side.getZ() == 175) == Evidence.READY,
                    "The actual new backing was rejected");
            Level0DoorWallRepair.restore(chunk, column, wall, ignored -> {});
            check(Level0DoorWallRepair.matchesFullWall(chunk, column, wall, trim), "Wrong restored profile");
        }
    }

    private static void stampedFullWallCanBeLowered() {
        var chunk = protoChunk(new ChunkPos(-4, 11));
        long key = chunk.getPos().toLong();
        var column = new DoorWallColumn(-62, 176, 33);
        var untracked = new DoorWallColumn(-62, 177, 33);
        var west = new BlockPos(-63, 32, 176);
        var east = new BlockPos(-61, 32, 176);
        var earlier = new BlockPos(-63, 32, 178);
        var before = new DoorWallPlan(List.of(), List.of(column));
        var after = new DoorWallPlan(List.of(column, untracked), List.of());
        var edit = new Edit(column, false, List.of(earlier, west, east));
        check(Level0DoorWallRepair.newlyClear(before, after).equals(List.of(column)), "Wrong reverse transition");
        check(Level0DoorWallRepair.evidence(edit, pos -> pos.equals(earlier)) == Evidence.BLOCKED,
                "A full side between the door and target must stop lowering");
        check(Level0DoorWallRepair.evidence(edit, pos -> pos.equals(east) ? null : false) == Evidence.MISSING,
                "An unavailable neighbor must not be assumed clear");
        check(Level0DoorWallRepair.evidence(edit, pos -> false) == Evidence.READY, "Clear prefix was rejected");
        var restore = new Edit(column, true, List.of(west, east));
        check(Level0DoorWallRepair.evidence(restore, pos -> false) == Evidence.BLOCKED,
                "Planned support alone must not trigger a write");
        check(Level0DoorWallRepair.evidence(restore, pos -> pos.equals(west) ? null : true) == Evidence.READY,
                "A measured full side is enough even if another side is unavailable");

        var data = new Level0SaveData();
        check(!data.hasBackedDoorWall(key, untracked), "Legacy walls must not acquire inferred provenance");
        var unrelated = new DoorWallColumn(-46, 176, 34);
        data.recordBackedDoorWalls(key, List.of(column, unrelated));
        data = Level0SaveData.load(data.save(new CompoundTag()));
        check(data.hasBackedDoorWall(key, column) && !data.hasBackedDoorWall(key, unrelated),
                "Provenance round trip lost the owned negative coordinate or accepted a foreign column");
        data.forgetBackedDoorWall(new BlockPos(-62, 36, 176));
        check(data.hasBackedDoorWall(key, column), "Ceiling edits must not clear wall provenance");
        data.forgetBackedDoorWall(new BlockPos(-62, 35, 176));
        check(!data.hasBackedDoorWalls(key), "An edited wall must lose provenance");

        var wall = Blocks.STONE.defaultBlockState();
        var trim = Blocks.GOLD_BLOCK.defaultBlockState();
        for (int y = 32; y <= 35; y++) {
            chunk.setBlockState(new BlockPos(-62, y, 176), y == 32 ? trim : wall, false);
        }
        var edited = new BlockPos(-62, 35, 176);
        chunk.setBlockState(edited, Blocks.DIAMOND_BLOCK.defaultBlockState(), false);
        check(!Level0DoorWallRepair.matchesFullWall(chunk, column, wall, trim), "A replaced block passed the wall check");
        chunk.setBlockState(edited, wall, false);
        check(Level0DoorWallRepair.matchesFullWall(chunk, column, wall, trim), "Intact wall was rejected");
        var changed = new ArrayList<BlockPos>();
        Level0DoorWallRepair.lower(chunk, column, changed::add);
        check(changed.equals(List.of(new BlockPos(-62, 34, 176), edited))
                && Level0DoorWallRepair.matchesLowWall(chunk, column, wall, trim),
                "Only the generated top may be cleared; the base and trim must remain");
    }

    private static ProtoChunk protoChunk(ChunkPos pos) {
        Registry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        Registry.register(biomes, Biomes.PLAINS, new Biome.BiomeBuilder().hasPrecipitation(false)
                .temperature(0.5f).downfall(0).specialEffects(new BiomeSpecialEffects.Builder()
                        .fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build())
                .mobSpawnSettings(MobSpawnSettings.EMPTY).generationSettings(BiomeGenerationSettings.EMPTY).build());
        return new ProtoChunk(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(0, 256), biomes, null);
    }

    private static Map<String, Object> read(String file) throws IOException {
        String path = "backrooms_config_defaults/levels/level0/" + file;
        try (var stream = Level0DoorWallRepairTest.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing " + path);
            return YamlMini.read(new String(stream.readAllBytes(), StandardCharsets.UTF_8), path);
        }
    }
}

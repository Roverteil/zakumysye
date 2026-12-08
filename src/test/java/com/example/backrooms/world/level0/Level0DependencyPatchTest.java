package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.level0.Level0DependencyPatch.Change;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import java.util.List;
import java.util.Map;

import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MIN_Y;

public final class Level0DependencyPatchTest {
    public static void main(String[] args) {
        GenerationTestSupport.bootstrap();
        var a = Blocks.AIR.defaultBlockState();
        var b = Blocks.STONE.defaultBlockState();
        var c = Blocks.COBBLESTONE.defaultBlockState();
        var cp = new ChunkPos(-4, 11);
        var pos = new BlockPos(-62, WALL_MIN_Y, 180);
        int key = Level0DependencyPatch.key(pos);
        assert Level0DependencyPatch.position(cp, key).equals(pos);

        var data = new Level0SaveData();
        long id = cp.toLong();
        data.mergeDependencyChanges(id, Map.of(key, new Change(a, b)));
        data = Level0SaveData.load(data.save(new CompoundTag()));
        assert data.getDependencyChanges(id).equals(Map.of(key, new Change(a, b)));
        data.mergeDependencyChanges(id, Map.of(key, new Change(b, c)));
        assert data.getDependencyChanges(id).equals(Map.of(key, new Change(a, c)));
        data.mergeDependencyChanges(id, Map.of(key, new Change(c, a)));
        assert data.getDependencyChanges(id).isEmpty() : "Returning to the original profile should cancel the patch";

        data.mergeDependencyChanges(id, Map.of(key, new Change(a, b)));
        data.mergeDependencyChanges(id, Map.of(key, new Change(c, a)));
        assert data.getDependencyChanges(id).isEmpty() : "An unproven chain must not become a new patch";

        data.mergeDependencyChanges(id, Map.of(key, new Change(a, c)));
        var biomes = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        Registry.register(biomes, Biomes.PLAINS, new Biome.BiomeBuilder().hasPrecipitation(false)
                .temperature(0.5f).downfall(0.0f)
                .specialEffects(new BiomeSpecialEffects.Builder()
                        .fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build())
                .mobSpawnSettings(MobSpawnSettings.EMPTY).generationSettings(BiomeGenerationSettings.EMPTY).build());
        var scratch = new ProtoChunk(cp, UpgradeData.EMPTY, LevelHeightAccessor.create(0, 256), biomes, null) {
            @Override
            public net.minecraft.world.level.block.state.BlockState getBlockState(BlockPos queried) {
                assert queried.equals(pos);
                return b;
            }
        };
        data.rebaseGeneratedDependencies(scratch);
        assert data.getDependencyChanges(id).equals(Map.of(key, new Change(b, c)));
        data.completeDependencyChanges(id, List.of(key));
        assert data.getDependencyChanges(id).isEmpty();
        schedulerBudgetAndRevision();
        System.out.println("Level 0 dependency journal regression passed");
    }

    private static void schedulerBudgetAndRevision() {
        long start = 1_000_000_000;
        var budget = new Level0RegenScheduler.PlanningBudget(start);
        for (int i = 0; i < Level0RegenScheduler.PLANNING_STEPS_PER_TICK; i++) {
            assert budget.take(start + 1);
        }
        assert !budget.take(start + 1) : "Too many planning steps in one tick";
        budget = new Level0RegenScheduler.PlanningBudget(start);
        assert budget.take(start + Level0RegenScheduler.PLANNING_NANOS_PER_TICK) : "A slow tick starved the planner";
        assert !budget.take(start + Level0RegenScheduler.PLANNING_NANOS_PER_TICK) : "Time budget was ignored";

        var data = new Level0SaveData();
        long before = data.phaseRevision();
        data.mergeDependencyChanges(0, Map.of(0, new Change(Blocks.AIR.defaultBlockState(),
                Blocks.STONE.defaultBlockState())));
        assert data.phaseRevision() == before : "Journal writes must not invalidate phase plans";
        data.bumpRoom("c_-3_6", 0, RandomSource.create(1L));
        assert data.phaseRevision() == before + 1 && data.getPhaseOrZero("c_-3_6") == 1
                : "A bump did not invalidate pending phase plans";
    }
}

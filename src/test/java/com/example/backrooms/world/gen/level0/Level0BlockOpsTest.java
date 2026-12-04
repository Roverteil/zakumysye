package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.GenerationTestSupport;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;

/** Records actual ChunkAccess calls, not just the coordinate helper; does not start a ServerLevel. */
public final class Level0BlockOpsTest {
    public static void main(String[] args) {
        GenerationTestSupport.bootstrap();
        Registry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        Registry.register(biomes, Biomes.PLAINS, new Biome.BiomeBuilder().hasPrecipitation(false)
                .temperature(0.5f).downfall(0.0f)
                .specialEffects(new net.minecraft.world.level.biome.BiomeSpecialEffects.Builder()
                        .fogColor(0).waterColor(0).waterFogColor(0).skyColor(0).build())
                .mobSpawnSettings(net.minecraft.world.level.biome.MobSpawnSettings.EMPTY)
                .generationSettings(net.minecraft.world.level.biome.BiomeGenerationSettings.EMPTY).build());
        for (ChunkPos cp : new ChunkPos[]{new ChunkPos(0, 0), new ChunkPos(10, -7), new ChunkPos(-10, 7)}) {
            RecordingChunk chunk = new RecordingChunk(cp, biomes);
            BlockPos.MutableBlockPos input = new BlockPos.MutableBlockPos(3, 36, 4);
            BlockPos expected = new BlockPos(cp.getMinBlockX() + 3, 36, cp.getMinBlockZ() + 4);
            check(Level0BlockOps.worldPosition(cp, input).equals(expected), "coordinate helper");
            Level0BlockOps.beginTracking();
            Level0BlockOps.setBlockSmart(chunk, input, Blocks.CHEST.defaultBlockState());
            var dirty = Level0BlockOps.finishTracking();
            check(chunk.lastRead.equals(expected) && chunk.lastWrite.equals(expected), "all positions must be world");
            check(dirty.dirty && dirty.minX == expected.getX() && dirty.maxX == expected.getX()
                    && dirty.minZ == expected.getZ() && dirty.minY == 36, "dirty bounds must be world");
            input.set(0, 0, 0);
            check(chunk.lastWrite.equals(expected), "setter must snapshot mutable input");
            check(chunk.lastRead.equals(expected), "BE lookup must receive an immutable position");
            check(chunk.getBlockEntity(expected) != null, "simulated automatic BE creation");
            check(chunk.getBlockEntity(new BlockPos(3, 36, 4)) == null || cp.equals(new ChunkPos(0, 0)),
                    "must not create BE at local position");
            Level0BlockOps.beginTracking();
            check(Level0BlockOps.setBlockSmart(chunk, new BlockPos(3, 36, 4), Blocks.CHEST.defaultBlockState()),
                    "ProtoChunk keeps unconditional-write semantics");
            check(Level0BlockOps.finishTracking().dirty, "unconditional same-state write remains dirty");
            check(chunk.lastRemoved == null && chunk.getBlockEntity(expected) != null,
                    "compatible BE must survive same-state writes");

            Level0BlockOps.setBlockSmart(chunk, new BlockPos(3, 36, 4), Blocks.STONE.defaultBlockState());
            check(expected.equals(chunk.lastRemoved) && chunk.getBlockEntity(expected) == null,
                    "incompatible BE removal must use world coordinates");
            // A stale BE must also be removed when the block state is already the requested one.
            chunk.setBlockEntity(new ChestBlockEntity(expected, Blocks.CHEST.defaultBlockState()));
            check(Level0BlockOps.setBlockSmart(chunk, new BlockPos(3, 36, 4), Blocks.STONE.defaultBlockState()),
                    "stale BE removal must count as change");
            check(chunk.getBlockEntity(expected) == null, "stale BE remains");
            int writes = chunk.writes;
            check(!Level0BlockOps.setLocal(chunk, cp.getMinBlockX(), cp.getMinBlockZ(),
                            cp.getMinBlockX() - 1, cp.getMinBlockZ(), 36, Blocks.STONE.defaultBlockState())
                    && chunk.writes == writes, "setLocal must reject a foreign slice before writing");
        }
        System.out.println("Level0BlockOpsTest: PASS (recording ProtoChunk; live LevelChunk still needs integration test)");
    }

    private static final class RecordingChunk extends ProtoChunk {
        private BlockPos lastRead;
        private BlockPos lastWrite;
        private BlockPos lastRemoved;
        private int writes;

        private RecordingChunk(ChunkPos pos, Registry<Biome> biomes) {
            super(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(0, 256), biomes, null);
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            lastRead = pos; // deliberately retain the argument to catch mutable scratch reuse
            return super.getBlockEntity(pos);
        }

        @Override
        public BlockState setBlockState(BlockPos pos, BlockState state, boolean moving) {
            lastWrite = pos;
            writes++;
            BlockState old = super.setBlockState(pos, state, moving);
            // Model the relevant LevelChunk callback: automatic BE gets the supplied position.
            if (state.is(Blocks.CHEST) && super.getBlockEntity(pos) == null) {
                setBlockEntity(new ChestBlockEntity(pos, state));
            }
            return old;
        }

        @Override
        public void removeBlockEntity(BlockPos pos) {
            lastRemoved = pos;
            super.removeBlockEntity(pos);
        }
    }
}

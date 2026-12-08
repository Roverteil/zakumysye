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
import static com.example.backrooms.world.gen.level0.Level0Constants.*;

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
        lowerCap(biomes);
        System.out.println("Level0BlockOpsTest: PASS (recording ProtoChunk)");
    }

    private static void lowerCap(Registry<Biome> biomes) {
        // The hole mask touches all four chunks at the negative/positive corner.
        var shafts = new Level0PrefabPlace.ShaftMask(5, 5);
        shafts.add(1, 1);
        shafts.add(2, 1);
        shafts.add(2, 2);
        shafts.add(4, 4);
        BlockState cap = Blocks.BEDROCK.defaultBlockState(), wall = Blocks.YELLOW_WOOL.defaultBlockState();
        for (int cx : new int[]{0, -1}) {
            for (int cz : new int[]{0, -1}) {
                var cp = new ChunkPos(cx, cz);
                var chunk = new RecordingChunk(cp, biomes);
                int minX = cp.getMinBlockX(), minZ = cp.getMinBlockZ();
                Level0BlockOps.restoreBelowFloor(chunk, minX, minZ, minX, minX + 15, minZ, minZ + 15,
                        UNDER_FLOOR_Y, cap);
                check(chunk.writes == 256, "fresh lower cap must write only the slab");
                for (int x = minX; x < minX + 16; x++) {
                    for (int z = minZ; z < minZ + 16; z++) {
                        if (shafts.contains(x + 2, z + 2)) Level0PrefabPlace.cutBottomShaft(chunk, minX, minZ, x, z);
                    }
                }
                Level0PrefabPlace.finishShafts(chunk, minX, minZ, -2, -2, UNDER_FLOOR_Y, shafts, wall, cap, true);
                for (int x = minX; x < minX + 16; x++) {
                    for (int z = minZ; z < minZ + 16; z++) {
                        int lx = x + 2, lz = z + 2;
                        if (shafts.contains(lx, lz)) {
                            for (int y = BOTTOM_CAP_Y; y <= UNDER_FLOOR_Y; y++) {
                                check(chunk.getBlockState(new BlockPos(x, y, z)).isAir(), "shaft was plugged");
                            }
                            continue;
                        }
                        boolean cardinal = false, inner = false, outer = false;
                        for (int a = 0; a < 5; a++) {
                            for (int b = 0; b < 5; b++) {
                                if (!shafts.contains(a, b)) continue;
                                int dx = Math.abs(lx - a), dz = Math.abs(lz - b);
                                cardinal |= dx + dz == 1;
                                inner |= Math.max(dx, dz) <= 1;
                                outer |= Math.max(dx, dz) <= 2;
                            }
                        }
                        var air = Blocks.AIR.defaultBlockState();
                        check(chunk.getBlockState(new BlockPos(x, UNDER_FLOOR_Y, z)).equals(cardinal ? wall : cap),
                                "slab / cardinal rim seam");
                        check(chunk.getBlockState(new BlockPos(x, 15, z)).equals(inner ? wall : outer ? cap : air),
                                "discontinuous liner or write beyond two-block ring");
                        check(chunk.getBlockState(new BlockPos(x, BOTTOM_CAP_Y, z)).equals(outer ? cap : air),
                                "unexpected bottom casing outside the shaft walls");
                    }
                }
                int outsideX = cx == 0 ? 8 : -8, outsideZ = cz == 0 ? 8 : -8;
                var outside = new BlockPos(outsideX, 15, outsideZ);
                chunk.setBlockState(outside, wall, false); // simulate an untouched legacy/player column
                Level0BlockOps.restoreBelowFloor(chunk, minX, minZ, -4, 4, -4, 4, BOTTOM_CAP_Y, cap);
                check(chunk.getBlockState(outside).equals(wall), "reset touched a column outside the old slice");
                for (int x = Math.max(minX, -4); x <= Math.min(minX + 15, 4); x++) {
                    for (int z = Math.max(minZ, -4); z <= Math.min(minZ + 15, 4); z++) {
                        check(chunk.getBlockState(new BlockPos(x, UNDER_FLOOR_Y, z)).equals(cap),
                                "shaft removal failed to restore the slab");
                        for (int y = BOTTOM_CAP_Y; y < UNDER_FLOOR_Y; y++) {
                            check(chunk.getBlockState(new BlockPos(x, y, z)).isAir(), "stale liner after reset");
                        }
                    }
                }
            }
        }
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

package com.example.backrooms.world.gen;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.world.level0.Level0Log;
import com.example.backrooms.world.level0.Level0SaveData;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.List;
import java.util.Optional;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.*;
import static com.example.backrooms.world.gen.level0.Level0CellMath.*;
import static com.example.backrooms.world.gen.level0.Level0Columns.*;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0Halls.*;
import static com.example.backrooms.world.gen.level0.Level0Lamps.*;
import static com.example.backrooms.world.gen.level0.Level0Partitions.*;
import static com.example.backrooms.world.gen.level0.Level0PrefabPlace.*;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Seeds.mixSeed;

/**
 * Level 0 generator: base mass and grid-based room and corridor carving.
 * Generation and regen share plans based on world seed, cell, phase, and config.
 * Low-wall placement also reads actual neighboring blocks.
 */
public class Level0ChunkGenerator extends ChunkGenerator {
    public static final Codec<Level0ChunkGenerator> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.getBiomeSource()),
            Codec.STRING.optionalFieldOf("style", LevelStyles.LEVEL0).forGetter(g -> g.style)
    ).apply(inst, Level0ChunkGenerator::new));

    private final String style;

    public Level0ChunkGenerator(BiomeSource biomes, String style) {
        super(biomes);
        this.style = style;
    }

    public String getStyle() {
        return style;
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    // Base mass: carpet, wallpaper, ceiling, and reality failure cap. No seed needed.

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random,
                                                        StructureManager structures, ChunkAccess chunk) {
        ChunkPos cp = chunk.getPos();
        fillBase(chunk, cp.getMinBlockX(), cp.getMinBlockZ(), this.style,
                cp.getMinBlockX(), cp.getMinBlockX() + 15, cp.getMinBlockZ(), cp.getMinBlockZ() + 15);
        return CompletableFuture.completedFuture(chunk);
    }

    // --- Carving: ServerLevel provides the world seed. ---

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        // Intentionally skip super: the Backrooms have no vanilla features such as trees or ores.
        net.minecraft.server.level.ServerLevel serverLevel = level.getLevel();
        Level0SaveData data = Level0SaveData.get(serverLevel);
        java.util.Map<String, Integer> phases = new java.util.HashMap<>();
        // Reads do not create entries: new cells have phase 0, which setCarvedPhase does not store.
        carve(chunk, serverLevel.getStructureManager(), serverLevel.getSeed(), this.style,
                roomId -> phases.computeIfAbsent(roomId, data::getPhaseOrZero),
                level::getBlockState);
        // Catch-up recarve needs the slice generations.
        long chunkLong = chunk.getPos().toLong();
        for (java.util.Map.Entry<String, Integer> e : phases.entrySet()) {
            data.setCarvedPhase(chunkLong, e.getKey(), e.getValue());
        }
    }

    /**
     * Carve rooms and corridors in this chunk; regen uses the same code.
     * The callback provides current phases, and writes stay inside the chunk.
     * Read connectors from 3x3 cells: tails cross boundaries, and stretch reaches face-2.
     * The interior owner-cell gate clips large NBTs. Backing and column components
     * are not guaranteed independent of generation order.
     * view reads world coordinates, including neighbors for hasFullBacking.
     */

    public static void carve(ChunkAccess chunk, StructureTemplateManager templates, long worldSeed, String style,
                             java.util.function.Function<String, Integer> phaseForRoom,
                             java.util.function.Function<BlockPos, BlockState> view) {
        if (!com.example.backrooms.config.BackroomsConfig.isModEnabled()) {
            return; // Disabled in config: leave solid mass without rooms.
        }
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForStyle(style));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForStyle(style));
        try {
            carveBound(chunk, templates, worldSeed, style, phaseForRoom, view, (ccx, ccz) -> true);
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    /**
     * Recarve the full interior only for {@code fullCell}; otherwise carve connectors.
     * This protects neighboring interiors only in carveCell. The column and lamp
     * passes still process the entire chunk.
     */
    public static void carveForRegen(ChunkAccess chunk, StructureTemplateManager templates, long worldSeed,
                                     String style,
                                     java.util.function.Function<String, Integer> phaseForRoom,
                                     java.util.function.Function<BlockPos, BlockState> view,
                                     java.util.function.BiPredicate<Integer, Integer> fullCell) {
        if (!com.example.backrooms.config.BackroomsConfig.isModEnabled()) {
            return;
        }
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForStyle(style));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForStyle(style));
        try {
            carveBound(chunk, templates, worldSeed, style, phaseForRoom, view, fullCell);
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    private static void carveBound(ChunkAccess chunk, StructureTemplateManager templates, long worldSeed, String style,
                             java.util.function.Function<String, Integer> phaseForRoom,
                             java.util.function.Function<BlockPos, BlockState> view,
                             java.util.function.BiPredicate<Integer, Integer> fullCell) {
        ChunkPos cp = chunk.getPos();
        int minX = cp.getMinBlockX();
        int minZ = cp.getMinBlockZ();

        int cellMinX = Math.floorDiv(minX, CELL);
        int cellMaxX = Math.floorDiv(minX + 15, CELL);
        int cellMinZ = Math.floorDiv(minZ, CELL);
        int cellMaxZ = Math.floorDiv(minZ + 15, CELL);
        for (int ccx = cellMinX - 1; ccx <= cellMaxX + 1; ccx++) {
            for (int ccz = cellMinZ - 1; ccz <= cellMaxZ + 1; ccz++) {
                int phase = phaseForRoom.apply(Level0Layout.roomId(ccx, ccz));
                carveCell(chunk, templates, minX, minZ, worldSeed, style, phase, ccx, ccz, phaseForRoom, view,
                        fullCell);
            }
        }
        // Place columns after carving connectors across 3x3 cells, but before lamps:
        // connectors clear air, columns add walls, and lamps see the final geometry.
        applyColumnComponents(chunk, minX, minZ, worldSeed, style,
                cellMinX, cellMaxX, cellMinZ, cellMaxZ, phaseForRoom);
        // Place lamps only after carving: a lamp at CEIL_Y needs air below it at WALL_MAX_Y.
        placeLamps(chunk, minX, minZ, worldSeed, phaseForRoom);
    }

    private static void carveCell(ChunkAccess chunk, StructureTemplateManager templates,
                                   int minX, int minZ, long worldSeed, String style, int phase, int ccx, int ccz,
                                   java.util.function.Function<String, Integer> phaseForRoom,
                                   java.util.function.Function<BlockPos, BlockState> view,
                                   java.util.function.BiPredicate<Integer, Integer> fullCell) {
        int baseX = ccx * CELL;
        int baseZ = ccz * CELL;
        // Carve only connectors for cells outside this chunk or excluded by fullCell.
        // Procedural rooms fit inside CELL, but large NBTs and their margins can extend
        // beyond it. Keep the owner-cell gate for compatibility; it cannot place those prefabs in full.
        if (baseX + CELL - 1 < minX || baseX > minX + 15 || baseZ + CELL - 1 < minZ || baseZ > minZ + 15
                || !fullCell.test(ccx, ccz)) {
            int[] r = roomRectOf(worldSeed, ccx, ccz, phase);
            connectEdges(chunk, minX, minZ, worldSeed, ccx, ccz, baseX, baseZ,
                    r[0], r[1], r[2], r[3], style, phase, phaseForRoom, view);
            return;
        }
        RandomSource rng = RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase));

        boolean spawnCell = Math.max(Math.abs(ccx), Math.abs(ccz)) <= SPAWN_STABLE_CELLS;
        int rx0;
        int rz0;
        int rx1;
        int rz1;
        boolean prefabPlaced = false;
        if (spawnCell) {
            // Spawn: clear the cell interior, leaving one-block walls.
            for (int lx = 1; lx < CELL - 1; lx++) {
                for (int lz = 1; lz < CELL - 1; lz++) {
                    for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                        setLocal(chunk, minX, minZ, baseX + lx, baseZ + lz, y, Air());
                    }
                }
            }
            rx0 = baseX + 1;
            rz0 = baseZ + 1;
            rx1 = baseX + CELL - 1;
            rz1 = baseZ + CELL - 1;
        } else {
            // RNG contract: always consume one nextFloat and b0, and b1 only for a selected prefab.
            // Rarity/index use a forked stream; legacy uses pick + nextBoolean.
            Optional<PrefabRooms.Prefab> prefab;
            Optional<com.example.backrooms.config.StructureEntry> entry = Optional.empty();
            Rotation rotation;
            if (cfg().prefabNewChance) {
                float f = rng.nextFloat();
                prefab = resolvePrefabCell(worldSeed, ccx, ccz, phase, f);
                if (prefab.isPresent()) {
                    // A resolved prefab has a manifest entry: the same resolver already checked the tall gate and registry.
                    entry = resolvePrefabEntry(worldSeed, ccx, ccz, phase, f);
                }
                boolean b0 = rng.nextBoolean();
                if (prefab.isPresent()) {
                    boolean b1 = rng.nextBoolean();
                    rotation = PrefabRooms.rotationFromBits(b0, b1);
                } else {
                    rotation = PrefabRooms.rotationLegacy(b0); // Unused; keep the stream in sync.
                }
            } else {
                prefab = PrefabRooms.pick(rng);
                rotation = PrefabRooms.rotationLegacy(rng.nextBoolean());
            }
            if (prefab.isPresent() && prefabTemplateReady(templates, prefab.get())
                    && !isPrefabOvercap(prefab.get(), rotation, ccx, ccz)) {
                prefabPlaced = true;
                // Plan doors from the selected prefab's rotated registry dimensions.
                Vec3i size = rotatedSize(prefab.get(), rotation);
                rx0 = baseX + (CELL - size.getX()) / 2;
                rz0 = baseZ + (CELL - size.getZ()) / 2;
                rx1 = rx0 + size.getX();
                rz1 = rz0 + size.getZ();
                // H is the declared height or sizeY; extra is the height above the NBT.
                int[] hp = heightPartsOf(worldSeed, ccx, ccz, phase);
                int h = hp != null ? hp[0] : prefab.get().sizeY();
                int extra = hp != null ? Math.max(0, hp[0] - hp[1]) : 0;
                boolean paletteSwap = entry.map(se -> se.palette).orElse(true);
                // Tall towers and prefabs with extra height (E>0) need an upper shaft
                // so the base ceiling and cap do not block the top.
                boolean shafted = cfg().prefabTallShaft && (prefab.get().tall() || extra > 0);
                // Depth cuts through the mass to the NBT; hole+depth would cut through its interior (warn below).
                int depth = depthPartsOf(worldSeed, ccx, ccz, phase);
                boolean deepShafted = depth > 0;
                // Lift offsets the origin after depth; 0 keeps the base height.
                int lift = liftPartsOf(worldSeed, ccx, ccz, phase);
                int originY = FLOOR_Y - (deepShafted ? depth : 0) + lift;
                if (cfg().prefabClearFirst) {
                    // Clear before placing NBT, or the template walls would be removed.
                    clearPrefabSurroundings(chunk, minX, minZ, rx0, rz0, rx1, rz1);
                }
                // Cut openings before placing NBT to preserve its columns and lower blocks.
                if (shafted) {
                    cutTallOpening(chunk, minX, minZ, rx0, rz0, rx1, rz1);
                }
                if (deepShafted) {
                    if (prefab.get().hole()) {
                        warnHoleDepth(entry.map(se -> se.id).orElse("?"));
                    }
                    cutBottomOpening(chunk, minX, minZ, rx0, rz0, rx1, rz1);
                }
                tryPlacePrefab(chunk, templates, minX, minZ, worldSeed, style,
                        prefab.get(), rotation, baseX, baseZ, paletteSwap, originY);
                if (shafted) {
                    // Top follows H+lift; the shell still joins the base at CEIL_Y/CAP_Y.
                    buildTallCasing(chunk, minX, minZ, style, rx0, rz0, rx1, rz1, h, lift);
                }
                if (deepShafted) {
                    // Bottom follows depth and lift; the shell meets UNDER_FLOOR_Y at the top.
                    buildBottomCasing(chunk, minX, minZ, style, rx0, rz0, rx1, rz1, depth, lift);
                }
                if (cfg().prefabTallShaft && cfg().prefabAirPlace && extra > 0) {
                    // Clear above the NBT up to H+lift across the exact planned footprint.
                    clearUpperAir(chunk, minX, minZ, rx0, rz0, rx1, rz1,
                            originY, prefab.get().sizeY(), h, lift);
                }
                if (!cfg().prefabClearFirst) {
                    // Config-backed legacy order: clearing after NBT removes its walls.
                    clearPrefabSurroundings(chunk, minX, minZ, rx0, rz0, rx1, rz1);
                }
            } else {
                // Rooms of size 12–24 and wide corridor halls (see buildConnector).
                int mx = 2 + rng.nextInt(4);
                int mz = 2 + rng.nextInt(4);
                int w = Math.min(12 + rng.nextInt(13), CELL - mx - 2);
                int d = Math.min(12 + rng.nextInt(13), CELL - mz - 2);
                rx0 = baseX + mx;
                rz0 = baseZ + mz;
                rx1 = rx0 + w;
                rz1 = rz0 + d;
                for (int wx = rx0; wx < rx1; wx++) {
                    for (int wz = rz0; wz < rz1; wz++) {
                        for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                            setLocal(chunk, minX, minZ, wx, wz, y, Air());
                        }
                    }
                }
            }
        }
        // Place procedural/spawn partitions before connectors carve air through them.
        if (!prefabPlaced) {
            PartitionLayout pl = computePartitions(worldSeed, ccx, ccz, phase, rx0, rz0, rx1, rz1);
            applyPartitions(chunk, minX, minZ, style, pl, view);
        }
        // Shared slots, 3x4 passages, and a dogleg when needed, including at spawn.
        connectEdges(chunk, minX, minZ, worldSeed, ccx, ccz, baseX, baseZ,
                rx0, rz0, rx1, rz1, style, phase, phaseForRoom, view);
    }

    /**
     * Connect the room rectangle to its cell edges.
     * Carve every open edge without a door count limit; even small rooms get
     * as many exits as the topology allows.
     */
    private static void connectEdges(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                     int ccx, int ccz, int baseX, int baseZ,
                                     int rx0, int rz0, int rx1, int rz1, String style, int phase,
                                     java.util.function.Function<String, Integer> phaseForRoom,
                                     java.util.function.Function<BlockPos, BlockState> view) {
        int used = 0;
        boolean suppressed = false;
        for (int d = 0; d < 4; d++) {
            if (isInternalFootprintEdge(worldSeed, ccx, ccz, d, phase, phaseForRoom)) {
                suppressed = true;
                continue; // Internal edge of a claimed footprint: no doors.
            }
            int[] slots = edgeSlots(worldSeed, ccx, ccz, DIRS[d][0], DIRS[d][1]);
            for (int p : slots) {
                buildConnector(chunk, minX, minZ, worldSeed, ccx, ccz, baseX, baseZ,
                        rx0, rz0, rx1, rz1, d, p, style, phase, phaseForRoom, view);
                used++;
            }
        }
        if (used == 0 && !suppressed) {
            // The spanning tree guarantees at least one exit. If plans somehow
            // disagree, carve a centered east door as a fallback.
            Level0Log.warn("cell {},{} has no doors, forcing east", ccx, ccz);
            buildConnector(chunk, minX, minZ, worldSeed, ccx, ccz, baseX, baseZ,
                    rx0, rz0, rx1, rz1, 0, CELL / 2, style, phase, phaseForRoom, view);
        }
    }

    /**
     * Passage from a room to the cell edge: a full-length 3x4 neck plus a dogleg
     * if the slot misses the room span.
     * Long corridors widen over hallRange; cfg().farInset controls the far inset.
     * Short edges (G == 2, in practice only between spawn plazas) merge into a
     * shared wall and door with no corridor (see tryMergeRooms).
     * The 3x3 cell scan writes tails into the current chunk.
     */
    private static void buildConnector(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                       int ccx, int ccz, int baseX, int baseZ,
                                       int rx0, int rz0, int rx1, int rz1, int dir, int p,
                                       String style, int phase,
                                       java.util.function.Function<String, Integer> phaseForRoom,
                                       java.util.function.Function<BlockPos, BlockState> view) {
        if (tryMergeRooms(chunk, minX, minZ, worldSeed, ccx, ccz, baseX, baseZ,
                rx0, rz0, rx1, rz1, dir, p, phaseForRoom)) {
            return; // Shared wall and door: no neck or hall needed.
        }
        // Shared slot plan after excluding merges: bounds, mode, span, mouth, and stretch.
        ConnectorPlan plan = planConnector(worldSeed, ccx, ccz, baseX, baseZ,
                rx0, rz0, rx1, rz1, phase, dir, p, phaseForRoom);
        // Trim uses separate RNG streams 9060/9070; block-state filters do not shift the plan.
        // Requires partitionsEnabled; footprintAnchor excludes prefab walls.
        boolean dressAllowed = !cfg().prefabFootprintAnchor || !isPrefabCell(worldSeed, ccx, ccz, phase);
        RandomSource rNeckLow = null;
        RandomSource rNeckDec = null;
        BlockState neckWall = null;
        BlockState neckDecor = null;
        if (cfg().partitionsEnabled) {
            rNeckLow = RandomSource.create(mixSeed(worldSeed, ccx * 8 + dir, ccz * 8 + dir, 9060 + p * 37 + phase));
            rNeckDec = RandomSource.create(mixSeed(worldSeed, ccx * 8 + dir, ccz * 8 + dir, 9070 + p * 37 + phase));
            neckWall = LevelPalettes.get(style).wall();
            neckDecor = LevelPalettes.swapForStyle(style, Blocks.YELLOW_WALLPAPER_DECORATIVE.get()
                    .defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        }
        int aw = baseX + p; // World coordinate of the slot center along the edge.
        int az = baseZ + p;
        switch (dir) {
            case 0 -> { // East: room x<rx1, boundary baseX + CELL.
                int border = baseX + CELL;
                carveBarX(chunk, minX, minZ, style, rx1 - 1, border + 1, az - 1, az + 1);
                if (az + 1 < rz0) {
                    carveBarX(chunk, minX, minZ, style, rx1 - 1, rx1 + 1, az - 1, rz0);
                } else if (az - 1 > rz1 - 1) {
                    carveBarX(chunk, minX, minZ, style, rx1 - 1, rx1 + 1, rz1 - 1, az + 1);
                }
                if (plan.range != null) {
                    widenHall(chunk, minX, minZ, worldSeed, style, ccx, ccz, dir, p,
                            plan.range[0], plan.range[1], az - 1, az + 1, true, phaseForRoom);
                }
                if (cfg().partitionsEnabled && dressAllowed) {
                    // Main door flanks (face x=rx1, opening az-1..az+1) only if
                    // the opening hits this wall; otherwise entry is through the dogleg.
                    if (az + 1 >= rz0 && az - 1 < rz1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rx1, az - 1, az + 1, rz0, rz1 - 1, false, rNeckLow, rNeckDec, view);
                    }
                    // Dogleg door flanks at z=rz0-1 or z=rz1 (north/south entry).
                    if (az + 1 < rz0) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rz0 - 1, rx1 - 1, rx1 + 1, rx0, rx1 - 1, true, rNeckLow, rNeckDec, view);
                    } else if (az - 1 > rz1 - 1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rz1, rx1 - 1, rx1 + 1, rx0, rx1 - 1, true, rNeckLow, rNeckDec, view);
                    }
                }
            }
            case 1 -> { // South: room z<rz1, boundary baseZ + CELL.
                int border = baseZ + CELL;
                carveBarZ(chunk, minX, minZ, style, aw - 1, aw + 1, rz1 - 1, border + 1);
                if (aw + 1 < rx0) {
                    carveBarZ(chunk, minX, minZ, style, aw - 1, rx0, rz1 - 1, rz1 + 1);
                } else if (aw - 1 > rx1 - 1) {
                    carveBarZ(chunk, minX, minZ, style, rx1 - 1, aw + 1, rz1 - 1, rz1 + 1);
                }
                if (plan.range != null) {
                    widenHall(chunk, minX, minZ, worldSeed, style, ccx, ccz, dir, p,
                            plan.range[0], plan.range[1], aw - 1, aw + 1, false, phaseForRoom);
                }
                if (cfg().partitionsEnabled && dressAllowed) {
                    // Main door flanks at z=rz1 and dogleg door flanks at x=rx0-1 or x=rx1.
                    if (aw + 1 >= rx0 && aw - 1 < rx1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rz1, aw - 1, aw + 1, rx0, rx1 - 1, true, rNeckLow, rNeckDec, view);
                    }
                    if (aw + 1 < rx0) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rx0 - 1, rz1 - 1, rz1 + 1, rz0, rz1 - 1, false, rNeckLow, rNeckDec, view);
                    } else if (aw - 1 > rx1 - 1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rx1, rz1 - 1, rz1 + 1, rz0, rz1 - 1, false, rNeckLow, rNeckDec, view);
                    }
                }
            }
            case 2 -> { // West: boundary baseX, room x>=rx0.
                int border = baseX;
                carveBarX(chunk, minX, minZ, style, border - 1, rx0 + 1, az - 1, az + 1);
                if (az + 1 < rz0) {
                    carveBarX(chunk, minX, minZ, style, rx0 - 1, rx0 + 1, az - 1, rz0);
                } else if (az - 1 > rz1 - 1) {
                    carveBarX(chunk, minX, minZ, style, rx0 - 1, rx0 + 1, rz1 - 1, az + 1);
                }
                if (plan.range != null) {
                    widenHall(chunk, minX, minZ, worldSeed, style, ccx, ccz, dir, p,
                            plan.range[0], plan.range[1], az - 1, az + 1, true, phaseForRoom);
                }
                if (cfg().partitionsEnabled && dressAllowed) {
                    // Main door flanks at x=rx0-1 and dogleg door flanks at z=rz0-1 or z=rz1.
                    if (az + 1 >= rz0 && az - 1 < rz1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rx0 - 1, az - 1, az + 1, rz0, rz1 - 1, false, rNeckLow, rNeckDec, view);
                    }
                    if (az + 1 < rz0) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rz0 - 1, rx0 - 1, rx0 + 1, rx0, rx1 - 1, true, rNeckLow, rNeckDec, view);
                    } else if (az - 1 > rz1 - 1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rz1, rx0 - 1, rx0 + 1, rx0, rx1 - 1, true, rNeckLow, rNeckDec, view);
                    }
                }
            }
            default -> { // North: boundary baseZ, room z>=rz0.
                int border = baseZ;
                carveBarZ(chunk, minX, minZ, style, aw - 1, aw + 1, border - 1, rz0 + 1);
                if (aw + 1 < rx0) {
                    carveBarZ(chunk, minX, minZ, style, aw - 1, rx0, rz0 - 1, rz0 + 1);
                } else if (aw - 1 > rx1 - 1) {
                    carveBarZ(chunk, minX, minZ, style, rx1 - 1, aw + 1, rz0 - 1, rz0 + 1);
                }
                if (plan.range != null) {
                    widenHall(chunk, minX, minZ, worldSeed, style, ccx, ccz, dir, p,
                            plan.range[0], plan.range[1], aw - 1, aw + 1, false, phaseForRoom);
                }
                if (cfg().partitionsEnabled && dressAllowed) {
                    // Main door flanks at z=rz0-1 and dogleg door flanks at x=rx0-1 or x=rx1.
                    if (aw + 1 >= rx0 && aw - 1 < rx1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rz0 - 1, aw - 1, aw + 1, rx0, rx1 - 1, true, rNeckLow, rNeckDec, view);
                    }
                    if (aw + 1 < rx0) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rx0 - 1, rz0 - 1, rz0 + 1, rz0, rz1 - 1, false, rNeckLow, rNeckDec, view);
                    } else if (aw - 1 > rx1 - 1) {
                        dressDoorFlanks(chunk, minX, minZ, neckWall, neckDecor,
                                rx1, rz0 - 1, rz0 + 1, rz0, rz1 - 1, false, rNeckLow, rNeckDec, view);
                    }
                }
            }
        }
    }

    /**
     * Carve a merge: extend the W/N room to the shared wall and open a door in it.
     * Carve only air at y=32..35; floor, ceiling, and lamps stay in place.
     * Both sides carve the same geometry, so it is idempotent.
     * Returns true when no corridor is needed.
     */
    private static boolean tryMergeRooms(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                         int ccx, int ccz, int baseX, int baseZ,
                                         int rx0, int rz0, int rx1, int rz1, int dir, int p,
                                         java.util.function.Function<String, Integer> phaseForRoom) {
        int[] m = mergeInfo(worldSeed, ccx, ccz, baseX, baseZ,
                rx0, rz0, rx1, rz1, dir, p, phaseForRoom);
        if (m == null) {
            return false;
        }
        int plane = m[0];
        int o0 = m[1];
        int o1 = m[2];
        boolean alongX = dir == 0 || dir == 2;
        // With G == 2, exactly two columns separate interiors: plane-1 for the
        // one-column extension, and plane for the shared wall with a door.
        if (alongX) {
            carveAir(chunk, minX, minZ, plane - 1, plane - 1, o0, o1 - 1);
            carveAir(chunk, minX, minZ, plane, plane, baseZ + p - 1, baseZ + p + 1);
        } else {
            carveAir(chunk, minX, minZ, o0, o1 - 1, plane - 1, plane - 1);
            carveAir(chunk, minX, minZ, baseX + p - 1, baseX + p + 1, plane, plane);
        }
        return true;
    }

    // --- The Backrooms are flat and do not use vanilla generation features. ---

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk) {
        // No surface pass; fillFromNoise and carve place everything.
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState random, net.minecraft.world.level.biome.BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, net.minecraft.world.level.levelgen.GenerationStep.Carving carver) {
        // No caves or ravines.
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        // No mobs here yet; inhabitants will use a separate spawning system.
    }

    @Override
    public int getGenDepth() {
        return 256;
    }

    @Override
    public int getSeaLevel() {
        return -63; // No sea.
    }

    @Override
    public int getMinY() {
        return 0;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return Level0BaseColumn.firstFreeHeight(getBaseColumn(x, z, level, random), type, level);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        return Level0BaseColumn.create(level, LevelPalettes.get(style),
                Blocks.REALITY_FAILURE_1.get().defaultBlockState());
    }

    @Override
    public void addDebugScreenInfo(List<String> list, RandomState random, BlockPos pos) {
        list.add("Backrooms style: " + style);
    }
}

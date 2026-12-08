package com.example.backrooms.world.gen;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.world.gen.level0.Level0Connectors;
import com.example.backrooms.world.gen.level0.Level0Connectors.Connector;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0PrefabSliceStamp;
import com.example.backrooms.world.gen.level0.Level0WallBacking;
import com.example.backrooms.world.level0.Level0DoorWallRepair;
import com.example.backrooms.world.level0.Level0SaveData;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.*;
import static com.example.backrooms.world.gen.level0.Level0CellMath.*;
import static com.example.backrooms.world.gen.level0.Level0Columns.*;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0Lamps.*;
import static com.example.backrooms.world.gen.level0.Level0Partitions.*;
import static com.example.backrooms.world.gen.level0.Level0PrefabPlace.*;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Seeds.mixSeed;

/**
 * Level 0 generator: base mass and grid-based room and corridor carving.
 * Generation and regen share plans based on world seed, cell, phase, and config.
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
        Map<String, Integer> phases = new HashMap<>();
        // Reads do not create entries: new cells have phase 0, which setCarvedPhase does not store.
        Function<String, Integer> phaseForRoom = roomId -> phases.computeIfAbsent(roomId, data::getPhaseOrZero);
        CarveResult carved = carveWithEvidence(
                chunk, serverLevel.getStructureManager(), serverLevel.getSeed(), this.style,
                phaseForRoom);
        long chunkLong = chunk.getPos().toLong();
        if (com.example.backrooms.config.BackroomsConfig.isModEnabled()) {
            int cx = Math.floorDiv(chunk.getPos().getMinBlockX(), CELL);
            int cz = Math.floorDiv(chunk.getPos().getMinBlockZ(), CELL);
            String owner = Level0Layout.roomId(cx, cz);
            data.setCarvedPhase(chunkLong, owner, phaseForRoom.apply(owner));
            data.setPrefabSlices(chunkLong, carved.slices());
            data.recordBackedDoorWalls(chunkLong, carved.backed());
            data.rebaseGeneratedDependencies(chunk);
        }
    }

    /**
     * Carve rooms and corridors in this chunk; regen uses the same code.
     * The callback provides current phases, and writes stay inside the chunk.
     * Read connectors from 3x3 cells: tails cross boundaries, and stretch reaches face-2.
     * Prefab slices use their own write bounds. Backing plans never read neighboring chunks.
     */

    public static Map<Level0PrefabSlices.Owner, Level0PrefabSliceStamp> carve(
            ChunkAccess chunk, StructureTemplateManager templates, long worldSeed, String style,
            Function<String, Integer> phaseForRoom) {
        return carveWithEvidence(chunk, templates, worldSeed, style, phaseForRoom).slices();
    }

    private record CarveResult(Map<Owner, Level0PrefabSliceStamp> slices, List<DoorWallColumn> backed) {
    }

    private static CarveResult carveWithEvidence(ChunkAccess chunk, StructureTemplateManager templates,
            long worldSeed, String style, Function<String, Integer> phaseForRoom) {
        if (!com.example.backrooms.config.BackroomsConfig.isModEnabled()) {
            return new CarveResult(Map.of(), List.of());
        }
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForStyle(style));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForStyle(style));
        try {
            Level0PrefabSlices plan = prefabPlan(templates, worldSeed, phaseForRoom);
            List<DoorWallColumn> backed = carveForRegen(chunk, templates, worldSeed, style, phaseForRoom, plan);
            return new CarveResult(plan.stamps(Rect.chunk(chunk.getPos())), backed);
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    public static Level0PrefabSlices prefabPlan(StructureTemplateManager templates, long seed,
                                                Function<String, Integer> phases) {
        return new Level0PrefabSlices(seed, phases, prefab -> prefabTemplateReady(templates, prefab), slice -> {
            var heights = prefabHeights(seed, slice);
            return heights.depth() == 0 && hasBottomShaft(templates, slice, heights.originY());
        });
    }

    /** Caller binds config, scopes writes, and keeps only returned candidates inside the reset region. */
    public static List<DoorWallColumn> carveForRegen(ChunkAccess chunk, StructureTemplateManager templates, long worldSeed,
                                      String style, Function<String, Integer> phaseForRoom, Level0PrefabSlices plan) {
        List<DoorWallColumn> backed = new ArrayList<>();
        plan.run(() -> {
            var input = prepareRender(templates, worldSeed, phaseForRoom, plan, Rect.chunk(chunk.getPos()),
                    columnPlans(worldSeed, phaseForRoom), s -> cellConnectors(worldSeed, phaseForRoom, s, true),
                    new ModePlans(worldSeed, phaseForRoom));
            carvePlanned(chunk, templates, worldSeed, style, phaseForRoom, plan, backed, input);
        });
        return List.copyOf(backed);
    }

    public static final class DependencyRenderer {
        private final StructureTemplateManager templates;
        private final long seed;
        private final String style;
        private final Function<String, Integer> phases;
        private final Level0PrefabSlices plan;
        private final Function<Domain, List<ColumnComponent>> columns;
        private final Map<Owner, List<Connector>> connectors = new HashMap<>();
        private final ModePlans lamps;

        public DependencyRenderer(StructureTemplateManager templates, long seed, String style,
                                  Function<String, Integer> phases, Level0PrefabSlices plan) {
            this.templates = templates;
            this.seed = seed;
            this.style = style;
            this.phases = phases;
            this.plan = plan;
            this.columns = columnPlans(seed, phases);
            this.lamps = new ModePlans(seed, phases);
        }

        public RenderInputs prepare(Rect rect) {
            RenderInputs[] result = new RenderInputs[1];
            plan.run(() -> result[0] = prepareRender(templates, seed, phases, plan, rect, columns,
                    source -> connectors.computeIfAbsent(source, s -> cellConnectors(seed, phases, s, false)),
                    lamps));
            return result[0];
        }

        public List<DoorWallColumn> render(ChunkAccess scratch, RenderInputs input) {
            Rect rect = input.rect;
            fillBasePlayable(scratch, rect.x0(), rect.z0(), style, rect.x0(), rect.x1() - 1, rect.z0(), rect.z1() - 1);
            List<DoorWallColumn> backed = new ArrayList<>();
            plan.run(() -> carvePlanned(scratch, templates, seed, style, phases, plan, backed, input));
            return backed;
        }

        public DoorWallPlan doorWalls(RenderInputs input) {
            if (input.backing == null) return EMPTY_DOOR_WALL_PLAN;
            DoorWallPlan[] result = {EMPTY_DOOR_WALL_PLAN};
            plan.run(() -> result[0] = collectDoorWallPlan(seed, phases, input.rect,
                    input.connectors, input.slices, input.backing, true));
            return result[0];
        }
    }

    public record RenderInputs(Rect rect, Owner owner, int phase, boolean ownerHasPrefab,
                               List<Level0PrefabSlices.Slice> slices, List<Connector> connectors,
                               Level0WallBacking backing, List<ColumnComponent> columns, ModeBoxes lamps) {
        public boolean sameAs(RenderInputs other, long seed) {
            return phase == other.phase && ownerHasPrefab == other.ownerHasPrefab && slices.equals(other.slices)
                    && connectors.equals(other.connectors)
                    && (backing == null ? other.backing == null : backing.sameOccupancy(other.backing))
                    && columnPaint(seed, columns, rect).equals(columnPaint(seed, other.columns, rect))
                    && lamps.sameAs(other.lamps);
        }
    }

    private static RenderInputs prepareRender(StructureTemplateManager templates, long seed,
            Function<String, Integer> phases, Level0PrefabSlices plan, Rect rect,
            Function<Domain, List<ColumnComponent>> columns, Function<Owner, List<Connector>> connectors,
            ModePlans lamps) {
        Owner owner = new Owner(Math.floorDiv(rect.x0(), CELL), Math.floorDiv(rect.z0(), CELL));
        List<Connector> local = new ArrayList<>();
        var backing = planDoorBacking(templates, seed, phases, plan, rect, local, columns, connectors);
        local.removeIf(c -> (c.doorway() == null || !c.doorway().wallBounds().intersects(rect))
                && c.openings().stream().noneMatch(o -> o.bounds().intersects(rect)));
        return new RenderInputs(rect, owner, phases.apply(owner.id()), plan.accepted(owner.x(), owner.z()) != null,
                plan.intersecting(rect), local, backing, columns.apply(Domain.ofCell(owner.x(), owner.z())),
                lamps.atChunk(rect.x0(), rect.z0()));
    }

    private static void carvePlanned(ChunkAccess chunk, StructureTemplateManager templates, long worldSeed,
                                       String style, Function<String, Integer> phaseForRoom, Level0PrefabSlices plan,
                                       List<DoorWallColumn> backed, RenderInputs input) {
        Rect chunkRect = input.rect;
        int minX = chunkRect.x0(), minZ = chunkRect.z0();
        if (!input.ownerHasPrefab) {
            carveProceduralRoom(chunk, minX, minZ, worldSeed, style, input.phase, input.owner.x(), input.owner.z());
        }
        var slices = input.slices;
        for (Level0PrefabSlices.Slice slice : slices) {
            placePrefabSlice(chunk, templates, minX, minZ, worldSeed, style, slice);
        }
        var connectors = input.connectors;
        var backing = input.backing;
        Level0WallBacking.Columns flankBacking = backing == null ? (x, z) -> true : backing::isFull;
        plan.protect(chunkRect, slices);
        for (Connector connector : connectors) {
            plan.connectorFor(connector.source().x(), connector.source().z());
            carveConnector(chunk, minX, minZ, worldSeed, style, connector, chunkRect, flankBacking);
        }
        plan.endConnectors();
        // Place columns after carving connectors across 3x3 cells, but before lamps:
        // connectors clear air, columns add walls, and lamps see the final geometry.
        applyColumnComponents(chunk, minX, minZ, worldSeed, style, input.columns);
        // Place lamps only after carving: a lamp at CEIL_Y needs air below it at WALL_MAX_Y.
        placeLamps(chunk, minX, minZ, worldSeed, phaseForRoom, input.lamps);
        if (backing != null) {
            BlockState wall = LevelPalettes.get(style).wall(), trim = doorTrim(style);
            for (DoorWallColumn column : collectDoorWallPlan(worldSeed, phaseForRoom, chunkRect,
                    connectors, slices, backing, false).backed()) {
                if (Level0DoorWallRepair.matchesFullWall(chunk, column, wall, trim)) backed.add(column);
            }
        }
    }

    private static Function<Domain, List<ColumnComponent>> columnPlans(long seed, Function<String, Integer> phases) {
        if (!cfg().columnsEnabled) return domain -> List.of();
        Map<Domain, List<ColumnComponent>> cache = new HashMap<>();
        return domain -> cache.computeIfAbsent(domain, d -> planColumnDomain(seed, d.cellX(), d.cellZ(), phases));
    }

    private static Level0WallBacking planDoorBacking(StructureTemplateManager templates, long seed,
            Function<String, Integer> phases, Level0PrefabSlices plan, Rect chunk,
            List<Connector> localConnectors, Function<Domain, List<ColumnComponent>> columns, boolean warnOnFallback) {
        return planDoorBacking(templates, seed, phases, plan, chunk, localConnectors, columns,
                source -> cellConnectors(seed, phases, source, warnOnFallback));
    }

    private static List<Connector> cellConnectors(long seed, Function<String, Integer> phases, Owner source, boolean warn) {
        int phase = phases.apply(source.id());
        return Level0Connectors.planCell(seed, source, phase,
                roomRectOf(seed, source.x(), source.z(), phase), warn, phases);
    }

    private static Level0WallBacking planDoorBacking(StructureTemplateManager templates, long seed,
            Function<String, Integer> phases, Level0PrefabSlices plan, Rect chunk,
            List<Connector> localConnectors, Function<Domain, List<ColumnComponent>> columns,
            Function<Owner, List<Connector>> sourceConnectors) {
        boolean needsBacking = cfg().partitionsEnabled && cfg().neckLowP > 0;
        int cellX = Math.floorDiv(chunk.x0(), CELL), cellZ = Math.floorDiv(chunk.z0(), CELL);
        Rect wallsInUse = null;
        for (int x = cellX - 1; x <= cellX + 1; x++) {
            for (int z = cellZ - 1; z <= cellZ + 1; z++) {
                for (Connector connector : sourceConnectors.apply(new Owner(x, z))) {
                    localConnectors.add(connector);
                    if (needsBacking && connector.doorway() != null) {
                        Rect wall = connector.doorway().wallBounds();
                        if (wall.intersects(chunk)) wallsInUse = wallsInUse == null ? wall : wallsInUse.union(wall);
                    }
                }
            }
        }
        if (wallsInUse == null) return null;

        // A flank can hit backing before reaching this chunk.
        Rect halo = wallsInUse.expanded(1);
        Level0WallBacking backing = new Level0WallBacking(halo);
        List<Level0PrefabSlices.Slice> slices = plan.intersecting(halo);
        int x0 = Math.floorDiv(halo.x0(), CELL), x1 = Math.floorDiv(halo.x1() - 1, CELL);
        int z0 = Math.floorDiv(halo.z0(), CELL), z1 = Math.floorDiv(halo.z1() - 1, CELL);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (plan.accepted(x, z) != null) continue;
                int phase = phases.apply(Level0Layout.roomId(x, z));
                int[] r = roomRectOf(seed, x, z, phase);
                PartitionLayout walls = computePartitions(seed, x, z, phase, r[0], r[1], r[2], r[3]);
                backing.room(new Rect(r[0], r[1], r[2], r[3]),
                        walls == null ? (wx, wz) -> false : walls::fullBeforeLowering);
            }
        }
        for (var slice : slices) {
            var heights = prefabHeights(seed, slice);
            planPrefabBacking(backing, templates, slice, heights.originY(),
                    heights.height(), heights.extra(), heights.depth(), heights.lift());
        }
        for (Connector connector : localConnectors) backing.carve(connector, slices);
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                if (Math.abs(x - cellX) <= 1 && Math.abs(z - cellZ) <= 1) continue;
                for (Connector connector : sourceConnectors.apply(new Owner(x, z))) {
                    backing.carve(connector, slices);
                }
            }
        }
        if (cfg().columnsEnabled) {
            Domain first = Domain.ofCell(x0, z0), last = Domain.ofCell(x1, z1);
            for (int x = first.cellX(); x <= last.cellX(); x += DOMAIN_CELLS) {
                for (int z = first.cellZ(); z <= last.cellZ(); z += DOMAIN_CELLS) {
                    backing.overlayColumns(columns.apply(new Domain(x, z)), slices);
                }
            }
        }
        return backing;
    }

    public record DoorWallColumn(int x, int z, int lowHeight) {
    }

    /** Backed walls use the first blocking sides; low walls require both sides of their entire clear prefix. */
    public record DoorWallPlan(List<DoorWallColumn> low, List<DoorWallColumn> backed,
                               Map<DoorWallColumn, List<BlockPos>> supports,
                               Map<DoorWallColumn, List<BlockPos>> clearance) {
        public DoorWallPlan(List<DoorWallColumn> low, List<DoorWallColumn> backed) {
            this(low, backed, Map.of(), Map.of());
        }
    }

    private static final DoorWallPlan EMPTY_DOOR_WALL_PLAN = new DoorWallPlan(List.of(), List.of());

    /**
     * Find generated doorway columns that are lowered or kept full by backing.
     * Ambiguous columns and anything in a procedural interior or prefab write set are not repairable here.
     */
    public static DoorWallPlan doorWallPlan(StructureTemplateManager templates, long seed,
            Function<String, Integer> phases, Level0PrefabSlices plan, Rect chunk) {
        if (!cfg().partitionsEnabled || !(cfg().neckLowP > 0)) return EMPTY_DOOR_WALL_PLAN;
        DoorWallPlan[] result = {EMPTY_DOOR_WALL_PLAN};
        plan.run(() -> {
            List<Connector> connectors = new ArrayList<>();
            var backing = planDoorBacking(templates, seed, phases, plan, chunk, connectors,
                    columnPlans(seed, phases), false);
            if (backing != null) {
                result[0] = collectDoorWallPlan(seed, phases, chunk, connectors, plan.intersecting(chunk), backing, true);
            }
        });
        return result[0];
    }

    private static DoorWallPlan collectDoorWallPlan(long seed, Function<String, Integer> phases, Rect chunk,
            List<Connector> connectors, List<Level0PrefabSlices.Slice> slices, Level0WallBacking backing,
            boolean includeEvidence) {
        Map<DoorWallColumn, List<BlockPos>> lowColumns = new LinkedHashMap<>();
        Map<DoorWallColumn, List<BlockPos>> backedColumns = new LinkedHashMap<>();
        Map<BlockPos, Integer> rolls = new HashMap<>();
        int cx = Math.floorDiv(chunk.x0(), CELL), cz = Math.floorDiv(chunk.z0(), CELL);
        int[] room = roomRectOf(seed, cx, cz, phases.apply(Level0Layout.roomId(cx, cz)));
        Rect interior = new Rect(room[0], room[1], room[2], room[3]);
        for (Connector connector : connectors) {
            var door = connector.doorway();
            if (door == null || !door.wallBounds().intersects(chunk)) continue;
            RandomSource low = doorLowRandom(seed, connector);
            var left = rollLowFlank(door.face(), door.openA() - 1, -1,
                    door.openA() - door.spanStart(), door.alongX(), low);
            var right = rollLowFlank(door.face(), door.openB() + 1, 1,
                    door.spanEnd() - door.openB(), door.alongX(), low);
            for (LowFlank flank : new LowFlank[]{left, right}) {
                if (flank == null) continue;
                int clear = flank.clearLength(backing::isFull);
                List<BlockPos> prefix = new ArrayList<>();
                List<BlockPos> supports = List.of();
                if (includeEvidence && clear < flank.length()) {
                    supports = flankSides(flank, clear).stream()
                            .filter(pos -> backing.isFull(pos.getX(), pos.getZ()))
                            .toList();
                }
                for (int i = 0; i < flank.length(); i++) {
                    boolean lowered = i < clear;
                    if (includeEvidence && lowered) prefix.addAll(flankSides(flank, i));
                    int x = flank.x(i), z = flank.z(i);
                    if (!chunk.contains(x, z) || interior.contains(x, z) || !backing.isUncoveredFullWall(x, z)) continue;
                    if (slices.stream().anyMatch(slice -> slice.writes().contains(x, z))) continue;
                    rolls.merge(new BlockPos(x, WALL_MIN_Y, z), 1, Integer::sum);
                    var column = new DoorWallColumn(x, z, flank.height());
                    if (lowered) {
                        lowColumns.put(column, includeEvidence ? List.copyOf(prefix) : List.of());
                    } else {
                        backedColumns.put(column, supports);
                    }
                }
            }
        }
        lowColumns.keySet().removeIf(c -> rolls.get(new BlockPos(c.x(), WALL_MIN_Y, c.z())) != 1);
        backedColumns.keySet().removeIf(c -> rolls.get(new BlockPos(c.x(), WALL_MIN_Y, c.z())) != 1);
        return new DoorWallPlan(List.copyOf(lowColumns.keySet()), List.copyOf(backedColumns.keySet()),
                includeEvidence ? Map.copyOf(backedColumns) : Map.of(),
                includeEvidence ? Map.copyOf(lowColumns) : Map.of());
    }

    private static List<BlockPos> flankSides(LowFlank flank, int i) {
        int x = flank.x(i), z = flank.z(i);
        return flank.alongX()
                ? List.of(new BlockPos(x, WALL_MIN_Y, z - 1), new BlockPos(x, WALL_MIN_Y, z + 1))
                : List.of(new BlockPos(x - 1, WALL_MIN_Y, z), new BlockPos(x + 1, WALL_MIN_Y, z));
    }

    private static RandomSource doorLowRandom(long seed, Connector connector) {
        int dir = connector.dir();
        return RandomSource.create(mixSeed(seed, connector.source().x() * 8 + dir,
                connector.source().z() * 8 + dir, 9060 + connector.slot() * 37 + connector.phase()));
    }

    public static BlockState doorTrim(String style) {
        return LevelPalettes.swapForStyle(style, Blocks.YELLOW_WALLPAPER_DECORATIVE.get()
                .defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
    }

    private static void carveConnector(ChunkAccess chunk, int minX, int minZ, long seed, String style,
                                        Connector connector, Rect chunkRect, Level0WallBacking.Columns backing) {
        for (var opening : connector.openings()) {
            Rect r = opening.bounds();
            if (opening.replaceFloor()) {
                carveBarX(chunk, minX, minZ, style, r.x0(), r.x1() - 1, r.z0(), r.z1() - 1);
            } else {
                carveAir(chunk, minX, minZ, r.x0(), r.x1() - 1, r.z0(), r.z1() - 1);
            }
        }
        var door = connector.doorway();
        if (door == null || !door.wallBounds().intersects(chunkRect)) return;
        int dir = connector.dir();
        int x = connector.source().x() * 8 + dir;
        int z = connector.source().z() * 8 + dir;
        int offset = connector.slot() * 37 + connector.phase();
        RandomSource low = doorLowRandom(seed, connector);
        RandomSource decor = RandomSource.create(mixSeed(seed, x, z, 9070 + offset));
        dressDoorFlanks(chunk, minX, minZ, LevelPalettes.get(style).wall(), doorTrim(style),
                door.face(), door.openA(), door.openB(), door.spanStart(), door.spanEnd(), door.alongX(),
                low, decor, backing);
    }

    private static void carveProceduralRoom(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                            String style, int phase, int ccx, int ccz) {
        int[] r = roomRectOf(worldSeed, ccx, ccz, phase);
        for (int wx = r[0]; wx < r[2]; wx++) {
            for (int wz = r[1]; wz < r[3]; wz++) {
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    setLocal(chunk, minX, minZ, wx, wz, y, Air());
                }
            }
        }
        applyPartitions(chunk, minX, minZ, style,
                computePartitions(worldSeed, ccx, ccz, phase, r[0], r[1], r[2], r[3]));
    }

    private record PrefabHeights(int height, int extra, int depth, int lift) {
        int originY() {
            return FLOOR_Y - depth + lift;
        }
    }

    private static PrefabHeights prefabHeights(long seed, Level0PrefabSlices.Slice slice) {
        int x = slice.owner().x(), z = slice.owner().z(), phase = slice.phase();
        int[] hp = heightPartsOf(seed, x, z, phase);
        return new PrefabHeights(hp != null ? hp[0] : slice.prefab().sizeY(),
                hp != null ? Math.max(0, hp[0] - hp[1]) : 0,
                depthPartsOf(seed, x, z, phase), liftPartsOf(seed, x, z, phase));
    }

    private static void placePrefabSlice(ChunkAccess chunk, StructureTemplateManager templates,
                                          int minX, int minZ, long seed, String style,
                                          Level0PrefabSlices.Slice slice) {
        var prefab = slice.prefab();
        var f = slice.footprint();
        var heights = prefabHeights(seed, slice);
        int h = heights.height(), extra = heights.extra(), depth = heights.depth(), lift = heights.lift();
        int originY = heights.originY();
        boolean shafted = cfg().prefabTallShaft && (prefab.tall() || extra > 0);
        if (cfg().prefabClearFirst) {
            clearPrefabSurroundings(chunk, minX, minZ, f.x0(), f.z0(), f.x1(), f.z1());
        }
        if (shafted) {
            cutTallOpening(chunk, minX, minZ, f.x0(), f.z0(), f.x1(), f.z1());
        }
        if (depth > 0) {
            if (prefab.hole()) {
                warnHoleDepth(PrefabRooms.shortId(prefab));
            }
            cutBottomOpening(chunk, minX, minZ, f.x0(), f.z0(), f.x1(), f.z1());
        } else if (lift < 0) {
            buildSunkenSupport(chunk, minX, minZ, style, f.x0(), f.z0(), f.x1(), f.z1(), originY);
        }
        tryPlacePrefab(chunk, templates, minX, minZ, seed, style, prefab, slice.rotation(),
                f.x0(), f.z0(), slice.paletteSwap(), originY, depth == 0);
        if (shafted) {
            buildTallCasing(chunk, minX, minZ, style, f.x0(), f.z0(), f.x1(), f.z1(), h, lift);
        }
        if (depth > 0) {
            buildBottomCasing(chunk, minX, minZ, style, f.x0(), f.z0(), f.x1(), f.z1(), depth, lift);
        }
        if (cfg().prefabTallShaft && cfg().prefabAirPlace && extra > 0) {
            clearUpperAir(chunk, minX, minZ, f.x0(), f.z0(), f.x1(), f.z1(), originY, prefab.sizeY(), h, lift);
        }
        if (!cfg().prefabClearFirst) {
            clearPrefabSurroundings(chunk, minX, minZ, f.x0(), f.z0(), f.x1(), f.z1());
        }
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

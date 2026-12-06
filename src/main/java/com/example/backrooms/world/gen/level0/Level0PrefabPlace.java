package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.LevelPalettes;
import com.example.backrooms.world.gen.PrefabRooms;
import com.example.backrooms.world.level0.Level0Log;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.*;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;

/**
 * Level 0 NBT prefab placement: clearing, template blocks, and shells.
 * Writes only the current chunk's slice.
 */
public final class Level0PrefabPlace {
    private static final Set<String> OVERCAP_WARNED = ConcurrentHashMap.newKeySet();

    static boolean isPrefabOvercap(PrefabRooms.Prefab prefab, Vec3i rotatedSize) {
        int cap = cfg().prefabMaxFootprint;
        if (cfg().prefabFootprintAnchor && (rotatedSize.getX() > cap || rotatedSize.getZ() > cap)) {
            if (OVERCAP_WARNED.add(PrefabRooms.shortId(prefab) + ":" + cap)) {
                Level0Log.warn("prefab {} exceeds footprint cap {}: procedural room fallback", prefab.id(), cap);
            }
            return true;
        }
        return false;
    }

    /**
     * Check before clearing: a missing or incompatible template falls back to a procedural room.
     */
    public static boolean prefabTemplateReady(StructureTemplateManager templates,
                                       PrefabRooms.Prefab prefab) {
        return matchesPrefabSize(templates.getOrCreate(prefab.id()), prefab);
    }

    private static boolean matchesPrefabSize(StructureTemplate template, PrefabRooms.Prefab prefab) {
        Vec3i size = template.getSize();
        return size.getX() == prefab.sizeX() && size.getY() == prefab.sizeY() && size.getZ() == prefab.sizeZ();
    }

    /**
     * Clear y=32..35 across the footprint with a margin of 2.
     * Run before placement, or after it with legacy clearFirst=false.
     */
    public static void clearPrefabSurroundings(ChunkAccess chunk, int minX, int minZ,
                                               int rx0, int rz0, int rx1, int rz1) {
        for (int wx = rx0 - 2; wx <= rx1 + 1; wx++) {
            for (int wz = rz0 - 2; wz <= rz1 + 1; wz++) {
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    setLocal(chunk, minX, minZ, wx, wz, y, Air());
                }
            }
        }
    }

    /**
     * Floor-level AIR cuts a shaft through y=BOTTOM_CAP_Y..UNDER_FLOOR_Y
     * (0..30: cap slab, mass, bottom cap) into the void below min_y.
     * The fall is fatal; it does not teleport players between levels.
     */
    public static void cutBottomShaft(ChunkAccess chunk, int minX, int minZ, int wx, int wz) {
        for (int y = BOTTOM_CAP_Y; y <= UNDER_FLOOR_Y; y++) {
            setLocal(chunk, minX, minZ, wx, wz, y, Air());
        }
    }

    /**
     * Line the shaft rim: replace the cap slabs (UNDER_FLOOR_Y) in the four adjacent
     * columns with style wallpaper so no reality failure layer shows around the hole
     * or hanging carpet. Write only to this chunk; the caller checks template markers
     * from every slice to cover chunk boundaries.
     */
    public static void dressShaftRim(ChunkAccess chunk, int minX, int minZ, String style,
                                      int wx, int wz) {
        BlockState cap = com.example.backrooms.block.Blocks.REALITY_FAILURE_1.get()
                .defaultBlockState();
        BlockState wall = LevelPalettes.get(style).wall();
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int lx = wx + d[0] - minX;
            int lz = wz + d[1] - minZ;
            if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
                continue;
            }
            if (chunk.getBlockState(new BlockPos(lx, UNDER_FLOOR_Y, lz)).equals(cap)) {
                setBlockSmart(chunk, new BlockPos(lx, UNDER_FLOOR_Y, lz), wall);
            }
        }
    }

    /**
     * Open the ceiling and cap before placing NBT, or clearing would remove its columns and lamps.
     */
    public static void cutTallOpening(ChunkAccess chunk, int minX, int minZ,
                                       int rx0, int rz0, int rx1, int rz1) {
        for (int wx = rx0; wx < rx1; wx++) {
            for (int wz = rz0; wz < rz1; wz++) {
                setLocal(chunk, minX, minZ, wx, wz, CEIL_Y, Air());
                setLocal(chunk, minX, minZ, wx, wz, CAP_Y, Air());
            }
        }
    }

    /**
     * If E &gt; 0, clear air above the placed NBT across the exact planned footprint,
     * from originY+sizeY through FLOOR_Y+H-1+lift inclusive.
     */
    public static void clearUpperAir(ChunkAccess chunk, int minX, int minZ,
                                       int rx0, int rz0, int rx1, int rz1,
                                       int originY, int sizeY, int h, int lift) {
        for (int y = originY + sizeY; y <= FLOOR_Y + h - 1 + lift; y++) {
            for (int wx = rx0; wx < rx1; wx++) {
                for (int wz = rz0; wz < rz1; wz++) {
                    setLocal(chunk, minX, minZ, wx, wz, y, Air());
                }
            }
        }
    }

    /**
     * Upper shell for tall prefabs or H &gt; sizeY, written per slice with setLocal.
     * Let F=[rx0,rx1)×[rz0,rz1) be the footprint and R1/R2 its first and second rings:
     * - R1: wallpaper at y=CEIL_Y..topWall, including the normal ceiling level;
     * - ceiling slab over F+R1 at ceilSlabY;
     * - R2: reality failure at y=CAP_Y..ceilSlabY (starts at y37, preserving
     *   neighboring ceilings at y36);
     * - reality failure cap over F+R1+R2 at capY.
     * Doors at WALL_MIN_Y..WALL_MAX_Y sit below the shell. The top follows H+lift;
     * R1/R2 still start at CEIL_Y/CAP_Y to meet the base mass.
     * The shell always uses style blocks; palette only affects the NBT.
     */
    public static void buildTallCasing(ChunkAccess chunk, int minX, int minZ, String style,
                                        int rx0, int rz0, int rx1, int rz1,
                                        int h, int lift) {
        int topWall = FLOOR_Y + h - 1 + lift;
        int ceilSlabY = topWall + 1;
        int capY = topWall + 2;
        BlockState wall = LevelPalettes.get(style).wall();
        BlockState ceiling = LevelPalettes.get(style).ceiling();
        BlockState cap = com.example.backrooms.block.Blocks.REALITY_FAILURE_1.get()
                .defaultBlockState();
        // R1: perimeter wallpaper, including corners.
        for (int y = CEIL_Y; y <= topWall; y++) {
            for (int wx = rx0 - 1; wx <= rx1; wx++) {
                setLocal(chunk, minX, minZ, wx, rz0 - 1, y, wall);
                setLocal(chunk, minX, minZ, wx, rz1, y, wall);
            }
            for (int wz = rz0; wz < rz1; wz++) {
                setLocal(chunk, minX, minZ, rx0 - 1, wz, y, wall);
                setLocal(chunk, minX, minZ, rx1, wz, y, wall);
            }
        }
        // Ceiling slab over F+R1.
        for (int wx = rx0 - 1; wx <= rx1; wx++) {
            for (int wz = rz0 - 1; wz <= rz1; wz++) {
                setLocal(chunk, minX, minZ, wx, wz, ceilSlabY, ceiling);
            }
        }
        // R2: reality failure from CAP_Y, leaving neighboring ceilings intact.
        for (int y = CAP_Y; y <= ceilSlabY; y++) {
            for (int wx = rx0 - 2; wx <= rx1 + 1; wx++) {
                setLocal(chunk, minX, minZ, wx, rz0 - 2, y, cap);
                setLocal(chunk, minX, minZ, wx, rz1 + 1, y, cap);
            }
            for (int wz = rz0 - 1; wz <= rz1; wz++) {
                setLocal(chunk, minX, minZ, rx0 - 2, wz, y, cap);
                setLocal(chunk, minX, minZ, rx1 + 1, wz, y, cap);
            }
        }
        // Reality failure cap over F+R1+R2.
        for (int wx = rx0 - 2; wx <= rx1 + 1; wx++) {
            for (int wz = rz0 - 2; wz <= rz1 + 1; wz++) {
                setLocal(chunk, minX, minZ, wx, wz, capY, cap);
            }
        }
    }

    /**
     * Open the mass below a deep prefab, mirroring cutTallOpening. Run before NBT
     * placement across the exact footprint at y=BOTTOM_CAP_Y..UNDER_FLOOR_Y
     * (bottom cap, mass, and cap slab). Place NBT afterward at originY=FLOOR_Y-D+lift
     * to preserve the bottom of the structure.
     */
    public static void cutBottomOpening(ChunkAccess chunk, int minX, int minZ,
                                         int rx0, int rz0, int rx1, int rz1) {
        for (int wx = rx0; wx < rx1; wx++) {
            for (int wz = rz0; wz < rz1; wz++) {
                for (int y = BOTTOM_CAP_Y; y <= UNDER_FLOOR_Y; y++) {
                    setLocal(chunk, minX, minZ, wx, wz, y, Air());
                }
            }
        }
    }

    /**
     * Lower shell for a deep prefab (depth D), mirroring buildTallCasing.
     * Let F=[rx0,rx1)×[rz0,rz1) be the footprint and R1/R2 its first and second rings:
     * - R1: wallpaper at y=botSlab..UNDER_FLOOR_Y;
     * - floor slab under F+R1 at botSlab (=FLOOR-D-1+lift);
     * - R2: reality failure at y=botSlab..UNDER_FLOOR_Y;
     * - reality failure cap under F+R1+R2 at botCap (=FLOOR-D-2+lift, ≥0 after clamping depth/lift).
     * Positive lift can raise the bottom slab. The shell bottom moves with the NBT (+lift),
     * but R1/R2 still end at UNDER_FLOOR_Y to meet the base mass.
     * The shell always uses style blocks; palette only affects the NBT.
     */
    public static void buildBottomCasing(ChunkAccess chunk, int minX, int minZ, String style,
                                          int rx0, int rz0, int rx1, int rz1,
                                          int d, int lift) {
        int botSlab = FLOOR_Y - d - 1 + lift;
        int botCap = FLOOR_Y - d - 2 + lift;
        BlockState wall = LevelPalettes.get(style).wall();
        BlockState floor = LevelPalettes.get(style).floor();
        BlockState cap = com.example.backrooms.block.Blocks.REALITY_FAILURE_1.get()
                .defaultBlockState();
        // R1: perimeter wallpaper, including corners.
        for (int y = botSlab; y <= UNDER_FLOOR_Y; y++) {
            for (int wx = rx0 - 1; wx <= rx1; wx++) {
                setLocal(chunk, minX, minZ, wx, rz0 - 1, y, wall);
                setLocal(chunk, minX, minZ, wx, rz1, y, wall);
            }
            for (int wz = rz0; wz < rz1; wz++) {
                setLocal(chunk, minX, minZ, rx0 - 1, wz, y, wall);
                setLocal(chunk, minX, minZ, rx1, wz, y, wall);
            }
        }
        // Floor slab under F+R1.
        for (int wx = rx0 - 1; wx <= rx1; wx++) {
            for (int wz = rz0 - 1; wz <= rz1; wz++) {
                setLocal(chunk, minX, minZ, wx, wz, botSlab, floor);
            }
        }
        // R2: reality failure through UNDER_FLOOR. Neighboring cap slabs already
        // use the same block, so replacing them is a no-op.
        for (int y = botSlab; y <= UNDER_FLOOR_Y; y++) {
            for (int wx = rx0 - 2; wx <= rx1 + 1; wx++) {
                setLocal(chunk, minX, minZ, wx, rz0 - 2, y, cap);
                setLocal(chunk, minX, minZ, wx, rz1 + 1, y, cap);
            }
            for (int wz = rz0 - 1; wz <= rz1; wz++) {
                setLocal(chunk, minX, minZ, rx0 - 2, wz, y, cap);
                setLocal(chunk, minX, minZ, rx1 + 1, wz, y, cap);
            }
        }
        // Reality failure cap under F+R1+R2.
        for (int wx = rx0 - 2; wx <= rx1 + 1; wx++) {
            for (int wz = rz0 - 2; wz <= rz1 + 1; wz++) {
                setLocal(chunk, minX, minZ, wx, wz, botCap, cap);
            }
        }
    }

    /**
     * Cache of complete block lists, independent of airPlace and style.
     * In 1.20.1 StructureTemplate uses identity equals/hashCode. A weak key ties
     * each entry to that template instance. The manager replaces instances after
     * reload/remove, so the same ID in a new world or datapack cannot reuse old blocks.
     * Values do not retain the template.
     */
    private static final Map<StructureTemplate, Map<PrefabBlockKey,
            List<StructureTemplate.StructureBlockInfo>>> PREFAB_BLOCK_CACHE = new WeakHashMap<>();

    private record PrefabBlockKey(Rotation rotation, int originY) {
    }

    /**
     * For load/fillFromWorld on an existing instance without replacing it.
     * Call after editing, when no readers are using the template.
     */
    public static void invalidatePrefabCache(StructureTemplate template) {
        synchronized (PREFAB_BLOCK_CACHE) {
            PREFAB_BLOCK_CACHE.remove(template);
        }
    }

    private static List<StructureTemplate.StructureBlockInfo> cachedPrefabBlocks(
            StructureTemplate template, Rotation rotation, int originY) {
        Map<PrefabBlockKey, List<StructureTemplate.StructureBlockInfo>> variants;
        synchronized (PREFAB_BLOCK_CACHE) {
            variants = PREFAB_BLOCK_CACHE.computeIfAbsent(template, ignored -> new ConcurrentHashMap<>());
        }
        PrefabBlockKey key = new PrefabBlockKey(rotation, originY);
        return variants.computeIfAbsent(key,
                ignored -> List.copyOf(readAllPrefabBlocks(template, rotation, originY)));
    }

    /** airPlace=false preserves legacy no-op placement without caching an empty list. */
    static List<StructureTemplate.StructureBlockInfo> blocksForPlacement(
            StructureTemplate template, Rotation rotation, int originY, boolean airPlace) {
        return airPlace ? cachedPrefabBlocks(template, rotation, originY) : List.of();
    }

    /** Project only prefab operations that can touch the wall band. */
    public static void planPrefabBacking(Level0WallBacking backing, StructureTemplateManager templates,
                                          Level0PrefabSlices.Slice slice, int originY,
                                          int height, int extra, int depth, int lift) {
        var footprint = slice.footprint();
        backing.fill(slice.writes(), WALL_MIN_Y, WALL_MAX_Y, true);
        if (!cfg().prefabClearFirst) return;
        var prefab = slice.prefab();
        StructureTemplate template = templates.getOrCreate(prefab.id());
        if (matchesPrefabSize(template, prefab)) {
            for (var info : blocksForPlacement(template, slice.rotation(), originY, cfg().prefabAirPlace)) {
                BlockPos p = info.pos();
                if (p.getY() < WALL_MIN_Y || p.getY() > WALL_MAX_Y) continue;
                int x = footprint.x0() + p.getX(), z = footprint.z0() + p.getZ();
                if (!backing.contains(x, z)) continue;
                // Style substitutions preserve air/solid; shaft markers are removed.
                backing.set(x, z, p.getY(), info.state().isAir()
                        || info.state().is(com.example.backrooms.block.Blocks.SHAFT_MARKER.get()));
            }
        }
        int top = FLOOR_Y + height - 1 + lift;
        if (cfg().prefabTallShaft && (prefab.tall() || extra > 0)) {
            backing.fill(footprint.expanded(1), top + 1, top + 1, false);
            backing.fill(slice.writes(), top + 2, top + 2, false);
        }
        if (depth > 0) {
            backing.fill(footprint.expanded(1), originY - 1, originY - 1, false);
            backing.fill(slice.writes(), originY - 2, originY - 2, false);
        }
        if (cfg().prefabTallShaft && cfg().prefabAirPlace && extra > 0) {
            backing.fill(footprint, originY + prefab.sizeY(), top, true);
        }
    }

    /**
     * Complete block list with footprint-local X/Z and world Y.
     */
    private static List<StructureTemplate.StructureBlockInfo> readAllPrefabBlocks(
            StructureTemplate template, Rotation rotation, int originY) {
        Vec3i size = template.getSize();
        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setRotation(rotation).setRotationPivot(BlockPos.ZERO);
        // Use the full template bounds, even if a border has no NBT entries.
        BlockPos rotatedFarCorner = StructureTemplate.calculateRelativePosition(settings,
                new BlockPos(size.getX() - 1, 0, size.getZ() - 1));
        int minX = Math.min(0, rotatedFarCorner.getX());
        int minZ = Math.min(0, rotatedFarCorner.getZ());
        CompoundTag tag = template.save(new CompoundTag());
        ListTag paletteTag;
        if (tag.contains(StructureTemplate.PALETTE_TAG, Tag.TAG_LIST)) {
            paletteTag = tag.getList(StructureTemplate.PALETTE_TAG, Tag.TAG_COMPOUND);
        } else {
            // Use the first palette variant.
            ListTag all = tag.getList(StructureTemplate.PALETTE_LIST_TAG, Tag.TAG_LIST);
            paletteTag = all.isEmpty() ? new ListTag() : all.getList(0);
        }
        List<BlockState> states = new java.util.ArrayList<>(paletteTag.size());
        for (int i = 0; i < paletteTag.size(); i++) {
            states.add(prefabStateFromNbt(paletteTag.getCompound(i)));
        }
        ListTag blocksTag = tag.getList(StructureTemplate.BLOCKS_TAG, Tag.TAG_COMPOUND);
        List<StructureTemplate.StructureBlockInfo> out =
                new java.util.ArrayList<>(blocksTag.size());
        for (int i = 0; i < blocksTag.size(); i++) {
            CompoundTag b = blocksTag.getCompound(i);
            ListTag pos = b.getList(StructureTemplate.BLOCK_TAG_POS, Tag.TAG_INT);
            BlockPos local = new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2));
            BlockPos rel = StructureTemplate.calculateRelativePosition(settings, local)
                    .offset(-minX, originY, -minZ);
            int si = b.getInt(StructureTemplate.BLOCK_TAG_STATE);
            BlockState st = (si >= 0 && si < states.size() ? states.get(si)
                    : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState())
                    .rotate(rotation);
            CompoundTag nbt = b.contains("nbt", Tag.TAG_COMPOUND) ? b.getCompound("nbt") : null;
            out.add(new StructureTemplate.StructureBlockInfo(rel, st, nbt));
        }
        return out;
    }

    /**
     * BlockState from an NBT palette entry ({Name, Properties?}).
     * Resolve via BuiltInRegistries because HolderGetter is unavailable during carving.
     * Use air for unknown blocks instead of failing generation; skip invalid properties.
     */
    private static BlockState prefabStateFromNbt(CompoundTag tag) {
        Block block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                new ResourceLocation(tag.getString("Name")));
        BlockState state = block.defaultBlockState();
        if (tag.contains("Properties", Tag.TAG_COMPOUND)) {
            CompoundTag props = tag.getCompound("Properties");
            StateDefinition<Block, BlockState> def = block.getStateDefinition();
            for (String key : props.getAllKeys()) {
                Property<?> prop = def.getProperty(key);
                if (prop != null) {
                    state = setPrefabProperty(state, prop, props.getString(key));
                }
            }
        }
        return state;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState setPrefabProperty(BlockState state, Property prop, String value) {
        java.util.Optional opt = prop.getValue(value);
        if (opt.isPresent()) {
            return state.setValue(prop, (Comparable) opt.get());
        }
        return state;
    }

    /** Places this chunk's slice from the planned footprint origin. */
    public static boolean tryPlacePrefab(ChunkAccess chunk, StructureTemplateManager templates,
                                          int minX, int minZ, long worldSeed, String style,
                                          PrefabRooms.Prefab prefab, Rotation rotation, int ox, int oz,
                                          boolean paletteSwap, int originY) {
        StructureTemplate template = templates.getOrCreate(prefab.id());
        if (!matchesPrefabSize(template, prefab)) {
            return false;
        }

        // The cache stores relative X/Z and world Y; add ox/oz to translate.
        boolean airPlace = cfg().prefabAirPlace;
        List<StructureTemplate.StructureBlockInfo> infos =
                blocksForPlacement(template, rotation, originY, airPlace);
        for (StructureTemplate.StructureBlockInfo info : infos) {
            BlockPos rp = info.pos();
            int wx = ox + rp.getX();
            int wz = oz + rp.getZ();
            int lx = wx - minX;
            int lz = wz - minZ;
            if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16 || !Level0BlockOps.permitsWrite(wx, wz)) {
                continue;
            }
            BlockState state = info.state();
            // paletteSwap affects only the NBT; the shell still uses style blocks.
            // Replace the marker with air and cut a shaft if it is at originY.
            boolean shaftMarker = state.is(
                    com.example.backrooms.block.Blocks.SHAFT_MARKER.get());
            BlockState placed = shaftMarker
                    ? Air() // With airPlace=false, infos is empty and no marker reaches here.
                    : (paletteSwap ? LevelPalettes.swapForStyle(style, state) : state);
            setBlockSmart(chunk, new BlockPos(lx, rp.getY(), lz), placed);
            // The NBT floor is at originY; AIR or a marker cuts through the lower mass into the void.
            if (rp.getY() == originY
                    && (shaftMarker || state.isAir())) {
                cutBottomShaft(chunk, minX, minZ, wx, wz);
            }
            // ProtoChunk does not create BEs automatically. For live chunks, also
            // install a fresh BE with deterministic flags and cooldowns.
            // Broken lamps get no BE; regen removes any stale one.
            if (cfg().prefabTallShaft) {
                createPrefabLampEntity(chunk, worldSeed, wx, rp.getY(), wz, placed);
            }
        }
        // Check shafts across all slices: a rim can touch this chunk even if
        // its marker was filtered out above. Writes remain chunk-local.
        if (airPlace) {
            for (StructureTemplate.StructureBlockInfo info : infos) {
                BlockPos rp = info.pos();
                if (rp.getY() != originY) {
                    continue;
                }
                BlockState state = info.state();
                boolean shaft = state.isAir() || state.is(
                        com.example.backrooms.block.Blocks.SHAFT_MARKER.get());
                if (!shaft) {
                    continue;
                }
                dressShaftRim(chunk, minX, minZ, style,
                        ox + rp.getX(), oz + rp.getZ());
            }
        }
        return true;
    }

    /**
     * BE for an NBT lamp, using makeLampBE: stable lamps never flicker, traps do
     * so 50% of the time, and buzzing lamps always flicker (roll from seed and position).
     * Non-lamps and broken lamps are no-ops; setBlockSmart already removed stale BEs
     * from broken lamps because the BE type does not accept them.
     */
    private static void createPrefabLampEntity(ChunkAccess chunk, long worldSeed,
                                               int wx, int wy, int wz, BlockState placed) {
        // Live chunks need ticker registration as well as an entry in the BE map.
        net.minecraft.world.level.block.entity.BlockEntity be =
                Level0Lamps.makeLampBE(placed, worldSeed, wx, wy, wz);
        if (be != null) {
            setBlockEntityTicking(chunk, be);
        }
    }

    private Level0PrefabPlace() {
    }
}

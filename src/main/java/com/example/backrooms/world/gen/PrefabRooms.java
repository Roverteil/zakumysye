package com.example.backrooms.world.gen;

import com.example.backrooms.Backrooms;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * Registry of NBT room prefabs: data/backrooms/structures/level0/*.nbt.
 * A new template needs a registry entry and an enabled entry in structures.yml.
 */
public class PrefabRooms {
    /**
     * NBT prefab descriptor: registered dimensions and tall/hole flags.
     * tall adds an upper shaft and shell with NBT lighting; hole opens into the void.
     * The planned footprint is the rotated registry size, capped by
     * LevelConfig.prefabMaxFootprint. The owner-cell gate can clip actual placement.
     */
    public record Prefab(ResourceLocation id, int sizeX, int sizeY, int sizeZ,
                         boolean tall, boolean hole) {
    }

    public static final Prefab PILLAR_ROOM = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/pillar_room"), 12, 5, 12,
            false, false);
    public static final Prefab CROSS_ROOM = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/cross_room"), 12, 5, 12,
            false, false);
    /**
     * Pit room: floor AIR opens the under-floor slab into a shaft to the void.
     */
    public static final Prefab HOLE_ROOM = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/hole_room"), 12, 5, 12,
            false, true);
    /**
     * Tall hall with a colonnade, crown, and NBT lamps; no grid lamps.
     */
    public static final Prefab TALL_HALL = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/tall_hall"), 12, 44, 12,
            true, false);
    public static final Prefab FOUR_PILLARS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/four_pillars"), 12, 6, 12,
            false, false);
    public static final Prefab PILLAR_GRID = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/pillar_grid"), 12, 6, 12,
            false, false);
    public static final Prefab CROSS_WALLS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/cross_walls"), 12, 6, 12,
            false, false);
    public static final Prefab T_PARTITION = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/t_partition"), 12, 6, 12,
            false, false);
    public static final Prefab L_CORNER = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/l_corner"), 12, 6, 12,
            false, false);
    public static final Prefab TWIN_WALLS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/twin_walls"), 12, 6, 12,
            false, false);
    public static final Prefab LONELY_COLUMN = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/lonely_column"), 12, 6, 12,
            false, false);
    public static final Prefab BROKEN_LIGHT = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/broken_light"), 12, 6, 12,
            false, false);
    public static final Prefab FLICKER_CORNERS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/flicker_corners"), 12, 6, 12,
            false, false);
    public static final Prefab DECOR_STRIPE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/decor_stripe"), 12, 6, 12,
            false, false);
    public static final Prefab CHARRED_CORNER = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/charred_corner"), 12, 6, 12,
            false, false);
    public static final Prefab BENCH_PLAZA = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/bench_plaza"), 12, 6, 12,
            false, false);
    public static final Prefab ALLEY_SIX = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/alley_six"), 12, 6, 12,
            false, false);
    public static final Prefab SILENT_EMPTY = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/silent_empty"), 12, 6, 12,
            false, false);
    public static final Prefab OFFSET_PAIR = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/offset_pair"), 12, 6, 12,
            false, false);
    public static final Prefab SPIRAL_THIN = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/spiral_thin"), 14, 6, 14,
            false, false);
    public static final Prefab SQUARE_RING = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/square_ring"), 14, 6, 14,
            false, false);
    public static final Prefab MAZE_QUAD = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/maze_quad"), 14, 6, 14,
            false, false);
    public static final Prefab HOLE_FRAMED = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/hole_framed"), 12, 6, 12,
            false, true);
    public static final Prefab HOLE_CORNER = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/hole_corner"), 12, 6, 12,
            false, true);
    public static final Prefab DOUBLE_HOLE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/double_hole"), 14, 6, 14,
            false, true);
    public static final Prefab MIXED_MATERIALS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/mixed_materials"), 12, 6, 12,
            false, false);
    public static final Prefab TRAP_CENTER = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/trap_center"), 12, 6, 12,
            false, false);
    public static final Prefab CHESS_COLUMNS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/chess_columns"), 14, 6, 14,
            false, false);
    public static final Prefab ZIGZAG_WALL = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/zigzag_wall"), 14, 6, 14,
            false, false);
    public static final Prefab WINDOW_WALL = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/window_wall"), 14, 6, 14,
            false, false);
    public static final Prefab DECOR_ARCHES = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/decor_arches"), 14, 6, 14,
            false, false);
    public static final Prefab BEAM_CEILING = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/beam_ceiling"), 14, 6, 14,
            false, false);
    public static final Prefab HALF_DARK = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/half_dark"), 14, 6, 14,
            false, false);
    public static final Prefab PILLAR_CIRCLE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/pillar_circle"), 14, 6, 14,
            false, false);
    /**
     * Bridges over pits; the shipped manifest sets lift=-1.
     */
    public static final Prefab CARPET_BRIDGES = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/carpet_bridges"), 26, 7, 10,
            false, true);
    public static final Prefab PIT_AVENUE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/pit_avenue"), 20, 6, 14,
            false, true);
    public static final Prefab CHECKER_HOLES = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/checker_holes"), 18, 6, 18,
            false, true);
    public static final Prefab BORDER_MAZE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/border_maze"), 20, 6, 20,
            false, false);
    public static final Prefab TALL_GATE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/tall_gate"), 10, 12, 10,
            true, false);
    public static final Prefab TWIN_TOWERS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/twin_towers"), 18, 14, 14,
            true, false);
    public static final Prefab CHARRED_SCAR = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/charred_scar"), 20, 6, 14,
            false, false);
    public static final Prefab LAMP_FOREST = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/lamp_forest"), 18, 6, 18,
            false, false);
    public static final Prefab MIRROR_POCKETS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/mirror_pockets"), 20, 6, 20,
            false, false);
    public static final Prefab HONEYCOMB = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/honeycomb"), 22, 6, 22,
            false, false);
    public static final Prefab BRIDGE_CHASM = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/bridge_chasm"), 22, 6, 12,
            false, true);
    public static final Prefab FLICKER_OPERA = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/flicker_opera"), 18, 6, 14,
            false, false);
    public static final Prefab DECOR_TEMPLE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/decor_temple"), 18, 6, 18,
            false, false);
    public static final Prefab ANCHOR_SHRINE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/anchor_shrine"), 16, 6, 16,
            false, false);
    public static final Prefab CAP_BUNKER = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/cap_bunker"), 16, 6, 16,
            false, false);
    public static final Prefab WALLPAPER_VILLAGE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/wallpaper_village"), 32, 6, 32,
            false, false);
    public static final Prefab SPIRAL_TOWER = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/spiral_tower"), 18, 26, 18,
            true, false);
    public static final Prefab COLOSSEUM = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/colosseum"), 30, 6, 30,
            false, false);
    public static final Prefab ISLAND_CHAIN = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/island_chain"), 28, 6, 28,
            false, true);
    public static final Prefab DARK_CATHEDRAL = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/dark_cathedral"), 20, 30, 24,
            true, false);
    public static final Prefab CHARRED_QUARTER = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/charred_quarter"), 30, 6, 26,
            false, false);
    public static final Prefab MIRROR_PALACE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/mirror_palace"), 30, 6, 30,
            false, false);
    public static final Prefab STEP_PYRAMID = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/step_pyramid"), 28, 10, 28,
            true, false);
    public static final Prefab LONG_CORRIDOR = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/long_corridor"), 48, 6, 10,
            false, false);
    public static final Prefab DEEP_WELL = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/deep_well"), 16, 24, 16,
            true, true);
    public static final Prefab EYE_ROOM = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/eye_room"), 26, 6, 26,
            false, false);
    public static final Prefab CHESS_BATTLE = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/chess_battle"), 28, 6, 28,
            false, false);
    public static final Prefab TRAP_LABYRINTH = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/trap_labyrinth"), 28, 6, 28,
            false, false);
    public static final Prefab HANGING_GARDEN = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/hanging_garden"), 26, 6, 26,
            false, false);
    public static final Prefab SILENT_ABYSS = new Prefab(
            new ResourceLocation(Backrooms.MOD_ID, "level0/silent_abyss"), 28, 6, 28,
            false, false);


    /**
     * Pick a prefab for the cell: ~18% pillars, ~12% cross, otherwise a procedural room.
     * The config-backed legacy picker consumes exactly one nextFloat from the cell RNG.
     */
    public static Optional<Prefab> pick(RandomSource rng) {
        return resolveLegacy(rng.nextFloat());
    }

    /** Legacy picker (fallback: newChance=false): 18% pillars, 12% cross. */
    public static Optional<Prefab> resolveLegacy(float f) {
        if (f < 0.18f) {
            return Optional.of(PILLAR_ROOM);
        }
        if (f < 0.30f) {
            return Optional.of(CROSS_ROOM);
        }
        return Optional.empty();
    }

    /**
     * Legacy one-bit rotation: true=NONE, false=180.
     * The four-way rotationFromBits uses the same b0.
     */
    public static net.minecraft.world.level.block.Rotation rotationLegacy(boolean b0) {
        return b0 ? net.minecraft.world.level.block.Rotation.NONE
                : net.minecraft.world.level.block.Rotation.CLOCKWISE_180;
    }

    /**
     * Two-bit rotation: TT=NONE, TF=90, FT=180, FF=270.
     * b0 is the same nextBoolean as in legacy, so procedural rooms do not shift;
     * b1 is an extra nextBoolean consumed only in the prefab branch.
     */
    public static net.minecraft.world.level.block.Rotation rotationFromBits(boolean b0, boolean b1) {
        if (b0) {
            return b1 ? net.minecraft.world.level.block.Rotation.NONE
                    : net.minecraft.world.level.block.Rotation.CLOCKWISE_90;
        }
        return b1 ? net.minecraft.world.level.block.Rotation.CLOCKWISE_180
                : net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90;
    }

    /** Short debug name without the namespace. */
    public static String shortId(Prefab p) {
        String path = p.id().getPath(); // level0/pillar_room
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    /**
     * Manifest index by basename; dimensions and flags are available without reading NBT.
     */
    private static final java.util.Map<String, Prefab> BY_SHORT_ID = Map.ofEntries(
            Map.entry(shortId(PILLAR_ROOM), PILLAR_ROOM),
            Map.entry(shortId(CROSS_ROOM), CROSS_ROOM),
            Map.entry(shortId(HOLE_ROOM), HOLE_ROOM),
            Map.entry(shortId(TALL_HALL), TALL_HALL),
            Map.entry(shortId(FOUR_PILLARS), FOUR_PILLARS),
            Map.entry(shortId(PILLAR_GRID), PILLAR_GRID),
            Map.entry(shortId(CROSS_WALLS), CROSS_WALLS),
            Map.entry(shortId(T_PARTITION), T_PARTITION),
            Map.entry(shortId(L_CORNER), L_CORNER),
            Map.entry(shortId(TWIN_WALLS), TWIN_WALLS),
            Map.entry(shortId(LONELY_COLUMN), LONELY_COLUMN),
            Map.entry(shortId(BROKEN_LIGHT), BROKEN_LIGHT),
            Map.entry(shortId(FLICKER_CORNERS), FLICKER_CORNERS),
            Map.entry(shortId(DECOR_STRIPE), DECOR_STRIPE),
            Map.entry(shortId(CHARRED_CORNER), CHARRED_CORNER),
            Map.entry(shortId(BENCH_PLAZA), BENCH_PLAZA),
            Map.entry(shortId(ALLEY_SIX), ALLEY_SIX),
            Map.entry(shortId(SILENT_EMPTY), SILENT_EMPTY),
            Map.entry(shortId(OFFSET_PAIR), OFFSET_PAIR),
            Map.entry(shortId(SPIRAL_THIN), SPIRAL_THIN),
            Map.entry(shortId(SQUARE_RING), SQUARE_RING),
            Map.entry(shortId(MAZE_QUAD), MAZE_QUAD),
            Map.entry(shortId(HOLE_FRAMED), HOLE_FRAMED),
            Map.entry(shortId(HOLE_CORNER), HOLE_CORNER),
            Map.entry(shortId(DOUBLE_HOLE), DOUBLE_HOLE),
            Map.entry(shortId(MIXED_MATERIALS), MIXED_MATERIALS),
            Map.entry(shortId(TRAP_CENTER), TRAP_CENTER),
            Map.entry(shortId(CHESS_COLUMNS), CHESS_COLUMNS),
            Map.entry(shortId(ZIGZAG_WALL), ZIGZAG_WALL),
            Map.entry(shortId(WINDOW_WALL), WINDOW_WALL),
            Map.entry(shortId(DECOR_ARCHES), DECOR_ARCHES),
            Map.entry(shortId(BEAM_CEILING), BEAM_CEILING),
            Map.entry(shortId(HALF_DARK), HALF_DARK),
            Map.entry(shortId(PILLAR_CIRCLE), PILLAR_CIRCLE),
            Map.entry(shortId(CARPET_BRIDGES), CARPET_BRIDGES),
            Map.entry(shortId(PIT_AVENUE), PIT_AVENUE),
            Map.entry(shortId(CHECKER_HOLES), CHECKER_HOLES),
            Map.entry(shortId(BORDER_MAZE), BORDER_MAZE),
            Map.entry(shortId(TALL_GATE), TALL_GATE),
            Map.entry(shortId(TWIN_TOWERS), TWIN_TOWERS),
            Map.entry(shortId(CHARRED_SCAR), CHARRED_SCAR),
            Map.entry(shortId(LAMP_FOREST), LAMP_FOREST),
            Map.entry(shortId(MIRROR_POCKETS), MIRROR_POCKETS),
            Map.entry(shortId(HONEYCOMB), HONEYCOMB),
            Map.entry(shortId(BRIDGE_CHASM), BRIDGE_CHASM),
            Map.entry(shortId(FLICKER_OPERA), FLICKER_OPERA),
            Map.entry(shortId(DECOR_TEMPLE), DECOR_TEMPLE),
            Map.entry(shortId(ANCHOR_SHRINE), ANCHOR_SHRINE),
            Map.entry(shortId(CAP_BUNKER), CAP_BUNKER),
            Map.entry(shortId(WALLPAPER_VILLAGE), WALLPAPER_VILLAGE),
            Map.entry(shortId(SPIRAL_TOWER), SPIRAL_TOWER),
            Map.entry(shortId(COLOSSEUM), COLOSSEUM),
            Map.entry(shortId(ISLAND_CHAIN), ISLAND_CHAIN),
            Map.entry(shortId(DARK_CATHEDRAL), DARK_CATHEDRAL),
            Map.entry(shortId(CHARRED_QUARTER), CHARRED_QUARTER),
            Map.entry(shortId(MIRROR_PALACE), MIRROR_PALACE),
            Map.entry(shortId(STEP_PYRAMID), STEP_PYRAMID),
            Map.entry(shortId(LONG_CORRIDOR), LONG_CORRIDOR),
            Map.entry(shortId(DEEP_WELL), DEEP_WELL),
            Map.entry(shortId(EYE_ROOM), EYE_ROOM),
            Map.entry(shortId(CHESS_BATTLE), CHESS_BATTLE),
            Map.entry(shortId(TRAP_LABYRINTH), TRAP_LABYRINTH),
            Map.entry(shortId(HANGING_GARDEN), HANGING_GARDEN),
            Map.entry(shortId(SILENT_ABYSS), SILENT_ABYSS));

    public static Collection<Prefab> all() {
        return BY_SHORT_ID.values();
    }

    /** Registry lookup by lowercase NBT basename; empty means unregistered. */
    public static Optional<Prefab> byShortId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_SHORT_ID.get(id.trim().toLowerCase()));
    }

    private PrefabRooms() {
    }
}

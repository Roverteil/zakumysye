package com.example.backrooms.world.gen.level0;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.LevelPalettes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.setBlockEntityTicking;
import static com.example.backrooms.world.gen.level0.Level0BlockOps.setBlockSmart;
import static com.example.backrooms.world.gen.level0.Level0BlockOps.setLocal;
import static com.example.backrooms.world.gen.level0.Level0CellMath.edgeSlots;
import static com.example.backrooms.world.gen.level0.Level0CellMath.roomRectOf;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Halls.ConnectorPlan;
import static com.example.backrooms.world.gen.level0.Level0Halls.planConnector;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isPrefabCell;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.prefabShellOf;
import static com.example.backrooms.world.gen.level0.Level0Seeds.*;

/**
 * Level 0 lamps: drifting grid, per-lamp rolls, modes, and final placement pass.
 * Planning uses coordinates, phases, and config; placement checks the carved air.
 * Grid walks stop at GRID_WALK_CAP; the final pass is not restricted by fullCell.
 */
public final class Level0Lamps {
    /** Limit on walks from zero. The grid stops beyond it; leave the algorithm unchanged here. */
    private static final int GRID_WALK_CAP = 200000;

    /**
     * Grid spacing is normally 5, with a 5% chance each of 4 and 6.
     * Roll using the line index counted from zero.
     */
    private static int gridStep(long worldSeed, int index, int salt) {
        float r = RandomSource.create(mixSeed(worldSeed, index, salt, 0)).nextFloat();
        if (r < 0.05f) {
            return 4;
        }
        if (r < 0.10f) {
            return 6;
        }
        return 5;
    }

    /**
     * Grid lines in inclusive world range [lo, hi]. Zero is always a line;
     * walk independently in each direction using gridStep.
     * Call once per range, not per position (placeLamps caches per chunk).
     * Each walk starts at zero and costs O(distance/5).
     */
    private static int[] gridLines(long worldSeed, int stepSalt, int lo, int hi) {
        java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
        int p = 0;
        int i = 0;
        while (p <= hi) {
            if (p >= lo) {
                out.add(p);
            }
            p += gridStep(worldSeed, i, stepSalt);
            i++;
            if (i > GRID_WALK_CAP) {
                break;
            }
        }
        p = 0;
        i = -1;
        while (true) {
            p -= gridStep(worldSeed, i, stepSalt);
            if (p < lo) {
                break;
            }
            // Walking down from zero, skip the first values above hi
            // when the entire window is negative.
            if (p <= hi) {
                out.add(p);
            }
            i--;
            if (i < -GRID_WALK_CAP) {
                break;
            }
        }
        out.sort(null);
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Zone jog step: equally likely −1, 0, or +1. Roll by zone index k from zero. */
    private static int gridZoneStep(long worldSeed, int k, int salt) {
        return RandomSource.create(mixSeed(worldSeed, k, salt, 0)).nextInt(3) - 1;
    }

    /** Uniform jog zone length of 5–15 blocks, rolled by zone index k from zero. */
    private static int gridZoneLen(long worldSeed, int k, int salt) {
        return 5 + RandomSource.create(mixSeed(worldSeed, k, salt, 0)).nextInt(11);
    }

    /** Clamp the jog walk so the origin offset stays within ±2. */
    private static int clampJog(int o) {
        return Math.max(-2, Math.min(2, o));
    }

    /**
     * Grid origin offset at each coordinate in [lo, hi] (array length hi-lo+1).
     * The axis is split into zones of 5–15 blocks from zero. Zone 0 has offset 0;
     * each later zone shifts by −1, 0, or +1 from the last, clamped to ±2.
     * Call once per chunk range, not per position.
     */
    private static int[] gridOffsets(long worldSeed, int lenSalt, int stepSalt, int lo, int hi) {
        int[] out = new int[hi - lo + 1];
        // Positive direction, including zone 0 with offset 0.
        int b = 0;
        int k = 0;
        int o = 0;
        while (b <= hi) {
            int e = b + gridZoneLen(worldSeed, k, lenSalt); // Exclusive.
            if (k > 0) {
                o = clampJog(o + gridZoneStep(worldSeed, k, stepSalt));
            }
            for (int q = Math.max(b, lo); q < Math.min(e, hi + 1); q++) {
                out[q - lo] = o;
            }
            b = e;
            k++;
            if (k > GRID_WALK_CAP) {
                break;
            }
        }
        // Negative direction.
        b = 0;
        k = -1;
        o = 0;
        while (b > lo) {
            int s = b - gridZoneLen(worldSeed, k, lenSalt); // Inclusive.
            o = clampJog(o + gridZoneStep(worldSeed, k, stepSalt));
            for (int q = Math.max(s, lo); q < Math.min(b, hi + 1); q++) {
                out[q - lo] = o;
            }
            b = s;
            k--;
            if (k < -GRID_WALK_CAP) {
                break;
            }
        }
        return out;
    }

    /**
     * Per position, roll for ceiling first, then trap, then stable versus buzzing
     * (odds from cfg()). Rolls use seed and position, not phase; null leaves the ceiling.
     * lampPerLampRolls=false skips the first two rolls.
     */
    public static BlockState pickLampState(long worldSeed, int wx, int wz) {
        if (cfg().lampPerLampRolls) {
            if (RandomSource.create(mixSeed(worldSeed, wx, wz, LAMP_CEIL_SALT)).nextFloat() < (float) cfg().lampCeilingP) {
                return null; // Keep the ceiling instead of placing a lamp.
            }
            if (RandomSource.create(mixSeed(worldSeed, wx, wz, LAMP_TRAP_SALT)).nextFloat() < (float) cfg().lampTrapP) {
                return Blocks.TRAP_LAMP.get().defaultBlockState(); // Trap lamp.
            }
        }
        if (!cfg().lampSplit) {
            return Blocks.BUZZING_LAMP.get().defaultBlockState();
        }
        float r = RandomSource.create(mixSeed(worldSeed, wx, wz, LAMP_SPLIT_SALT)).nextFloat();
        if (r < (float) cfg().lampSteadyP) {
            return Blocks.STEADY_BUZZING_LAMP.get().defaultBlockState();
        }
        return Blocks.BUZZING_LAMP.get().defaultBlockState();
    }

    // Lamp modes apply to an entire room or corridor.
    /**
     * NORMAL uses standard rolls; TRAP uses all trap lamps; BROKEN uses all
     * broken lamps; DARK leaves the ceiling bare.
     * Values rank severity: the higher (darker) mode wins where volumes overlap.
     */
    public static final int LAMP_MODE_NORMAL = 0;
    public static final int LAMP_MODE_TRAP = 1;
    public static final int LAMP_MODE_BROKEN = 2;
    public static final int LAMP_MODE_DARK = 3;

    /** Mode letter for `debug geom`: n/D/B/T. */
    public static char lampModeLetter(int mode) {
        return switch (mode) {
            case LAMP_MODE_DARK -> 'D';
            case LAMP_MODE_BROKEN -> 'B';
            case LAMP_MODE_TRAP -> 'T';
            default -> 'n';
        };
    }

    /** One mode roll: each special outcome has probability p (0.5% in production, 20% in debug). */
    private static int lampModeFromRoll(float r) {
        float p = cfg().lampDebugHighP ? 0.20f : 0.005f;
        if (r < p) {
            return LAMP_MODE_DARK;
        }
        if (r < 2 * p) {
            return LAMP_MODE_BROKEN;
        }
        if (r < 3 * p) {
            return LAMP_MODE_TRAP;
        }
        return LAMP_MODE_NORMAL;
    }

    /**
     * Room mode for the whole interior, based on cell (ccx,ccz) and phase.
     * Spawn and prefabs stay NORMAL to preserve the stable spawn and unique rooms.
     * Mode depends on phase, so regen reshuffles it.
     */
    public static int roomLampMode(long worldSeed, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return LAMP_MODE_NORMAL;
        }
        if (isPrefabCell(worldSeed, ccx, ccz, phase)) {
            return LAMP_MODE_NORMAL;
        }
        return lampModeFromRoll(
                RandomSource.create(mixSeed(worldSeed, ccx, ccz, LAMP_ROOM_MODE_SALT + phase)).nextFloat());
    }

    /**
     * Corridor mode for a slot. The canonical edge owns it, with endpoints ordered
     * as in edgeSlots (A to B east/south; p is the slot). Phases follow that order,
     * so both sides agree regardless of neighboring phase bumps.
     * Spawn or a prefab on either side keeps the corridor NORMAL.
     */
    public static int hallLampMode(long worldSeed, int ax, int az, int bx, int bz,
                            int p, int phaseA, int phaseB) {
        if (Level0Layout.isSpawnCell(ax, az) || Level0Layout.isSpawnCell(bx, bz)) {
            return LAMP_MODE_NORMAL;
        }
        if (isPrefabCell(worldSeed, ax, az, phaseA) || isPrefabCell(worldSeed, bx, bz, phaseB)) {
            return LAMP_MODE_NORMAL;
        }
        int dirAB = bx > ax ? 0 : 1; // Canonical A to B: east or south.
        long h = mixSeed(worldSeed, ax * 4 + dirAB, az, LAMP_HALL_MODE_SALT + p)
                ^ mixSeed(worldSeed, bx, bz, phaseA * 131 + phaseB + 7);
        return lampModeFromRoll(RandomSource.create(h).nextFloat());
    }

    /**
     * NBT-only lighting zone: the upper shell (footprint+2 for R1/R2 and slabs)
     * of tall prefabs and prefabs with explicit height. Grid lamps would cut into
     * the shell. placeLamps and healing share this check; ordinary prefabs
     * without upper shells are not excluded.
     */
    static boolean isNbtLampZone(java.util.List<int[]> tallShells, int wx, int wz) {
        for (int[] fp : tallShells) {
            if (wx >= fp[0] - 2 && wx < fp[2] + 2 && wz >= fp[1] - 2 && wz < fp[3] + 2) {
                return true;
            }
        }
        return false;
    }

    /**
     * Shared lamp BE constructor; null for broken lamps and non-lamps.
     * flick is deterministic: false for stable, 50/50 for traps using seed,
     * position, and salt 9240 (indistinguishable from normal lamps), true for buzzing.
     */
    static net.minecraft.world.level.block.entity.BlockEntity makeLampBE(
            BlockState state, long worldSeed, int wx, int wy, int wz) {
        if (state.is(Blocks.BUZZING_LAMP_BROKEN.get())) {
            return null; // Broken lamps neither light nor tick.
        }
        boolean steady = state.is(Blocks.STEADY_BUZZING_LAMP.get());
        boolean trap = state.is(Blocks.TRAP_LAMP.get());
        boolean buzz = state.is(Blocks.BUZZING_LAMP.get());
        if (!steady && !trap && !buzz) {
            return null; // Not a lamp.
        }
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.BaseEntityBlock beBlock)) {
            return null;
        }
        net.minecraft.world.level.block.entity.BlockEntity be =
                beBlock.newBlockEntity(new BlockPos(wx, wy, wz), state);
        if (be instanceof com.example.backrooms.block.entity.LampBlockEntity lamp) {
            boolean flick;
            if (steady) {
                flick = false;
            } else if (trap) {
                flick = RandomSource.create(mixSeed(worldSeed, wx, wz, LAMP_TRAP_FLICKER_SALT)).nextFloat() < 0.5f;
            } else {
                flick = true;
            }
            lamp.setCanFlicker(flick);
            lamp.seedCooldowns(worldSeed, wx, wz);
        }
        return be;
    }

    /**
     * Shared lamp write path. setBlockSmart writes the block and removes invalid
     * stale BEs; broken lamps and ceiling blocks get none. Working lamps get a fresh
     * BE through setBlockEntityTicking, which registers the ticker on live chunks.
     * Contents match deterministic makeLampBE, so the write is idempotent.
     */
    public static void writeLampState(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                int wx, int y, int wz, BlockState want) {
        if (!Level0BlockOps.permitsWrite(wx, wz)) {
            return;
        }
        setLocal(chunk, minX, minZ, wx, wz, y, want);
        net.minecraft.world.level.block.entity.BlockEntity be = makeLampBE(want, worldSeed, wx, y, wz);
        if (be != null) {
            setBlockEntityTicking(chunk, be);
        }
    }

    /**
     * Lamp at CEIL_Y: writeLampState creates the BE explicitly for ProtoChunk
     * and registers the ticker for LevelChunk. The BE position is in world coordinates.
     */
    private static void placeLamp(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                  int wx, int wz, BlockState state) {
        writeLampState(chunk, minX, minZ, worldSeed, wx, CEIL_Y, wz, state);
    }

    /**
     * Special-mode corridor boxes for the cell: {x0,x1,z0,z1,mode}, using
     * inclusive world coordinates. Normal corridors use standard rolls and need no box.
     * Geometry follows buildConnector/describeGeom: full-length neck, hallSpan,
     * and mouth. Rooms own doglegs and merges. Along the axis, [roomSide, farSide]
     * can stretch to face-2; across it, use the hall span or 3-block neck plus the mouth.
     * W/N boxes cover one column of their own interior because roomSide is inclusive.
     * This is deterministic: the corridor check runs before the room check.
     */
    private static java.util.List<int[]> hallLampBoxes(long worldSeed, int ccx, int ccz,
                                                       int baseX, int baseZ, int rx0, int rz0, int rx1, int rz1,
                                                       java.util.function.Function<String, Integer> phaseForRoom) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int d = 0; d < 4; d++) {
            int[] slots = edgeSlots(worldSeed, ccx, ccz, DIRS[d][0], DIRS[d][1]);
            for (int p : slots) {
                ConnectorPlan plan = planConnector(worldSeed, ccx, ccz, baseX, baseZ,
                        rx0, rz0, rx1, rz1, phaseForRoom.apply(Level0Layout.roomId(ccx, ccz)), d, p, phaseForRoom);
                if (plan.merged) {
                    continue; // Merge: the rooms own the lamps.
                }
                int mode = hallLampMode(worldSeed, plan.ax, plan.az, plan.bx, plan.bz,
                        p, plan.phaseA, plan.phaseB);
                if (mode == LAMP_MODE_NORMAL) {
                    continue;
                }
                boolean axisX = plan.axis;
                int t0 = plan.ac0;
                int t1 = plan.ac1;
                int[] stretch = null;
                if (!plan.shortNeck && plan.range != null && plan.span != null) {
                    t0 = plan.span[0];
                    t1 = plan.span[1];
                    if (plan.mouth != null) {
                        t0 = Math.min(t0, plan.mouth[0]);
                        t1 = Math.max(t1, plan.mouth[1] - 1);
                    }
                    stretch = plan.stretch;
                }
                out.add(Level0LampGeometry.box(axisX, plan.roomSide, plan.farSide, t0, t1, stretch, mode));
            }
        }
        return out;
    }

    /**
     * Idempotent lamp pass at the end of carve(): place lamps only above air
     * at y=WALL_MAX, not over solid walls.
     * Cache the grid once per chunk (lines with a ±2 jog margin and zone offsets).
     * Walks from zero cost O(distance); the 16×16 loop only checks the cached tables.
     * pickLampState returns null to leave the ceiling (2%).
     * First check special corridor modes from 3x3 cells; darkest wins on overlap.
     * Otherwise use the current room's interior (roomRectOf, exclusive ends).
     * roomLampMode keeps prefabs/spawn NORMAL. phaseForRoom matches carving.
     */
    public static void placeLamps(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                   java.util.function.Function<String, Integer> phaseForRoom) {
        placeLamps(chunk, minX, minZ, worldSeed, phaseForRoom,
                new ModePlans(worldSeed, phaseForRoom).atChunk(minX, minZ));
    }

    public record ModeBoxes(java.util.List<int[]> halls, java.util.List<int[]> shells) {
        public boolean sameAs(ModeBoxes other) {
            return sameBoxes(halls, other.halls) && sameBoxes(shells, other.shells);
        }

        private static boolean sameBoxes(java.util.List<int[]> a, java.util.List<int[]> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) {
                if (!java.util.Arrays.equals(a.get(i), b.get(i))) return false;
            }
            return true;
        }
    }

    public static final class ModePlans {
        private final long seed;
        private final java.util.function.Function<String, Integer> phases;
        private final java.util.Map<Level0PrefabSlices.Owner, ModeBoxes> cells = new java.util.HashMap<>();

        public ModePlans(long seed, java.util.function.Function<String, Integer> phases) {
            this.seed = seed;
            this.phases = phases;
        }

        public ModeBoxes atChunk(int minX, int minZ) {
            var halls = new java.util.ArrayList<int[]>();
            var shells = new java.util.ArrayList<int[]>();
            if (cfg().lampSpaceModes || cfg().prefabTallShaft) {
                for (int x = Math.floorDiv(minX, CELL) - 1; x <= Math.floorDiv(minX + 15, CELL) + 1; x++) {
                    for (int z = Math.floorDiv(minZ, CELL) - 1; z <= Math.floorDiv(minZ + 15, CELL) + 1; z++) {
                        ModeBoxes cell = cells.computeIfAbsent(new Level0PrefabSlices.Owner(x, z), this::atCell);
                        for (var hall : cell.halls()) {
                            if (hall[0] <= minX + 15 && hall[1] >= minX && hall[2] <= minZ + 15 && hall[3] >= minZ) {
                                halls.add(hall);
                            }
                        }
                        shells.addAll(cell.shells());
                    }
                }
            }
            return new ModeBoxes(halls, shells);
        }

        private ModeBoxes atCell(Level0PrefabSlices.Owner owner) {
            int x = owner.x(), z = owner.z(), phase = phases.apply(owner.id());
            java.util.List<int[]> halls = java.util.List.of(), shells = java.util.List.of();
            if (cfg().lampSpaceModes) {
                var room = roomRectOf(seed, x, z, phase);
                halls = hallLampBoxes(seed, x, z, x * CELL, z * CELL, room[0], room[1], room[2], room[3], phases);
            }
            if (cfg().prefabTallShaft) {
                var shell = prefabShellOf(seed, x, z, phase);
                if (shell != null) shells = java.util.List.of(shell);
            }
            return new ModeBoxes(halls, shells);
        }
    }

    public static void placeLamps(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                   java.util.function.Function<String, Integer> phaseForRoom, ModeBoxes modes) {
        // Grid cache for this chunk.
        boolean[] xHit = new boolean[20];
        boolean[] zHit = new boolean[20];
        int[] ox = new int[16]; // X-line jog by Z (zero when disabled).
        int[] oz = new int[16]; // Z-line jog by X.
        int xBase = minX - 2;
        int zBase = minZ - 2;
        if (cfg().lampGridJitter) {
            for (int q : gridLines(worldSeed, GRID_X_STEP_SALT, xBase, xBase + 19)) {
                xHit[q - xBase] = true;
            }
            for (int q : gridLines(worldSeed, GRID_Z_STEP_SALT, zBase, zBase + 19)) {
                zHit[q - zBase] = true;
            }
            ox = gridOffsets(worldSeed, GRID_OX_LEN_SALT, GRID_OX_STEP_SALT, minZ, minZ + 15);
            oz = gridOffsets(worldSeed, GRID_OZ_LEN_SALT, GRID_OZ_STEP_SALT, minX, minX + 15);
        } else {
            for (int q = xBase; q < xBase + 20; q++) {
                xHit[q - xBase] = Math.floorMod(q, 5) == 0;
            }
            for (int q = zBase; q < zBase + 20; q++) {
                zHit[q - zBase] = Math.floorMod(q, 5) == 0;
            }
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (!chunk.getBlockState(pos.set(x, WALL_MAX_Y, z)).isAir()) {
                    continue; // No lamp above a wall.
                }
                int wx = minX + x;
                int wz = minZ + z;
                // Upper shell lighting is NBT-only; healing uses the same check.
                if (cfg().prefabTallShaft && isNbtLampZone(modes.shells(), wx, wz)) {
                    continue;
                }
                if (!xHit[wx + ox[z] - xBase] || !zHit[wz + oz[x] - zBase]) {
                    continue;
                }
                BlockState st = decideLampState(worldSeed, wx, wz, phaseForRoom, modes.halls());
                if (st == null) {
                    continue; // Keep the ceiling instead of placing a lamp.
                }
                placeLamp(chunk, minX, minZ, worldSeed, wx, wz, st);
            }
        }
    }

    /**
     * Choose the lamp at a position, or null for a bare ceiling.
     * Shared by placeLamps and healCeilingChunk.
     * hallBoxes contains special-mode corridor boxes; normal ones are omitted.
     */
    private static BlockState decideLampState(long worldSeed, int wx, int wz,
                                              java.util.function.Function<String, Integer> phaseForRoom,
                                              java.util.List<int[]> hallBoxes) {
        if (!cfg().lampSpaceModes) {
            return pickLampState(worldSeed, wx, wz);
        }
        int sm = LAMP_MODE_NORMAL;
        for (int[] b : hallBoxes) {
            if (wx >= b[0] && wx <= b[1] && wz >= b[2] && wz <= b[3] && b[4] > sm) {
                sm = b[4]; // Darkest mode wins on overlap.
            }
        }
        if (sm == LAMP_MODE_NORMAL) {
            // Check the current room's interior (exclusive ends).
            int ccx = Math.floorDiv(wx, CELL);
            int ccz = Math.floorDiv(wz, CELL);
            int phase = phaseForRoom.apply(Level0Layout.roomId(ccx, ccz));
            int[] r = roomRectOf(worldSeed, ccx, ccz, phase);
            if (wx >= r[0] && wx < r[2] && wz >= r[1] && wz < r[3]) {
                sm = roomLampMode(worldSeed, ccx, ccz, phase);
            }
        }
        if (sm == LAMP_MODE_DARK) {
            return null; // Bare ceiling, no lamps.
        } else if (sm == LAMP_MODE_BROKEN) {
            return Blocks.BUZZING_LAMP_BROKEN.get().defaultBlockState();
        } else if (sm == LAMP_MODE_TRAP) {
            return Blocks.TRAP_LAMP.get().defaultBlockState();
        } else {
            return pickLampState(worldSeed, wx, wz);
        }
    }

    /**
     * Explicit admin relamp command: restore ceilings and four lamp types to the
     * grid and decideLampState, removing extra BEs and adding missing ones.
     * Keep an existing BE on a matching block without checking its flags.
     * May replace player-edited ceilings and lamps; skips other blocks and upper
     * NBT shell zones. Walls should have a bare ceiling above them.
     * Call on the server thread with a LevelChunk and bound config/manifest.
     * Returns {removed, added}.
     */
    public static int[] healCeilingChunk(net.minecraft.server.level.ServerLevel level,
                                        net.minecraft.world.level.chunk.LevelChunk chunk,
                                        long worldSeed, String style,
                                        java.util.function.Function<String, Integer> phaseForRoom) {
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        // Same volumes as placeLamps: corridors and tall shells from 3x3 cells.
        java.util.List<int[]> hallBoxes = new java.util.ArrayList<>();
        java.util.List<int[]> tallShells = new java.util.ArrayList<>();
        if (cfg().lampSpaceModes || cfg().prefabTallShaft) {
            int cellMinX = Math.floorDiv(minX, CELL);
            int cellMaxX = Math.floorDiv(minX + 15, CELL);
            int cellMinZ = Math.floorDiv(minZ, CELL);
            int cellMaxZ = Math.floorDiv(minZ + 15, CELL);
            for (int ccx = cellMinX - 1; ccx <= cellMaxX + 1; ccx++) {
                for (int ccz = cellMinZ - 1; ccz <= cellMaxZ + 1; ccz++) {
                    int phase = phaseForRoom.apply(Level0Layout.roomId(ccx, ccz));
                    if (cfg().lampSpaceModes) {
                        int[] r = roomRectOf(worldSeed, ccx, ccz, phase);
                        hallBoxes.addAll(hallLampBoxes(worldSeed, ccx, ccz,
                                ccx * CELL, ccz * CELL, r[0], r[1], r[2], r[3], phaseForRoom));
                    }
                    if (cfg().prefabTallShaft) {
                        int[] shell = prefabShellOf(worldSeed, ccx, ccz, phase);
                        if (shell != null) {
                            tallShells.add(shell);
                        }
                    }
                }
            }
        }
        // Cache the grid as in placeLamps.
        boolean[] xHit = new boolean[20];
        boolean[] zHit = new boolean[20];
        int[] ox = new int[16];
        int[] oz = new int[16];
        int xBase = minX - 2;
        int zBase = minZ - 2;
        if (cfg().lampGridJitter) {
            for (int q : gridLines(worldSeed, GRID_X_STEP_SALT, xBase, xBase + 19)) {
                int i = q - xBase;
                if (i >= 0 && i < 20) xHit[i] = true;
            }
            for (int q : gridLines(worldSeed, GRID_Z_STEP_SALT, zBase, zBase + 19)) {
                int i = q - zBase;
                if (i >= 0 && i < 20) zHit[i] = true;
            }
            ox = gridOffsets(worldSeed, GRID_OX_LEN_SALT, GRID_OX_STEP_SALT, minZ, minZ + 15);
            oz = gridOffsets(worldSeed, GRID_OZ_LEN_SALT, GRID_OZ_STEP_SALT, minX, minX + 15);
        } else {
            for (int q = xBase; q < xBase + 20; q++) {
                xHit[q - xBase] = Math.floorMod(q, 5) == 0;
            }
            for (int q = zBase; q < zBase + 20; q++) {
                zHit[q - zBase] = Math.floorMod(q, 5) == 0;
            }
        }
        BlockState ceiling = LevelPalettes.get(style).ceiling();
        net.minecraft.world.level.block.Block buzz = Blocks.BUZZING_LAMP.get();
        net.minecraft.world.level.block.Block steady = Blocks.STEADY_BUZZING_LAMP.get();
        net.minecraft.world.level.block.Block trap = Blocks.TRAP_LAMP.get();
        net.minecraft.world.level.block.Block broken = Blocks.BUZZING_LAMP_BROKEN.get();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int removed = 0;
        int added = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int wx = minX + x;
                int wz = minZ + z;
                BlockState cur = level.getBlockState(pos.set(wx, CEIL_Y, wz));
                boolean curIsLamp = cur.is(buzz) || cur.is(steady) || cur.is(trap) || cur.is(broken);
                boolean curIsCeiling = cur.is(ceiling.getBlock());
                if (!curIsLamp && !curIsCeiling) {
                    continue; // Leave unrelated blocks (player builds) alone.
                }
                // Lamps in NBT zones belong to the template, not the grid.
                // Use the same check as placeLamps (tall shells only): generation
                // places grid lamps in ordinary prefabs, so healing repairs those too.
                if (isNbtLampZone(tallShells, wx, wz)) {
                    continue;
                }
                boolean belowAir = level.getBlockState(pos.set(wx, WALL_MAX_Y, wz)).isAir();
                BlockState want = null;
                if (belowAir) {
                    int xi = wx + ox[z] - xBase;
                    int zi = wz + oz[x] - zBase;
                    if (xi >= 0 && xi < 20 && zi >= 0 && zi < 20 && xHit[xi] && zHit[zi]) {
                        want = decideLampState(worldSeed, wx, wz, phaseForRoom, hallBoxes);
                    }
                }
                if (want == null) {
                    // Expect a bare ceiling. Chunk writes do not send packets;
                    // setBlockSmart clears stale BEs, then updates are sent in bulk.
                    if (curIsLamp) {
                        setBlockSmart(chunk, new BlockPos(x, CEIL_Y, z), ceiling);
                        removed++;
                    } else {
                        // Even a ceiling block can have an incompatible orphaned BE.
                        BlockPos wpos = new BlockPos(wx, CEIL_Y, wz);
                        if (chunk.getBlockEntity(wpos) != null) {
                            chunk.removeBlockEntity(wpos);
                            removed++;
                        }
                    }
                } else {
                    // Expect a lamp. Compare block types only; brightness and LIT can change.
                    if (cur.is(want.getBlock())) {
                        BlockPos wpos = new BlockPos(wx, CEIL_Y, wz);
                        if (cur.is(broken)) {
                            // Broken lamps have no BE; remove a stale one without changing the block.
                            if (chunk.getBlockEntity(wpos) != null) {
                                chunk.removeBlockEntity(wpos);
                                removed++;
                            }
                        } else if (chunk.getBlockEntity(wpos) == null) {
                            // Matching block but missing BE (z/s/t in debug lamps):
                            // install a fresh deterministic BE.
                            writeLampState(chunk, minX, minZ, worldSeed, wx, CEIL_Y, wz, want);
                            added++;
                        }
                        continue;
                    }
                    // Block type differs (ceiling to lamp, or one lamp type to another).
                    // Replacement creates a fresh deterministic BE and may overwrite
                    // a player-edited lamp or ceiling at this position.
                    writeLampState(chunk, minX, minZ, worldSeed, wx, CEIL_Y, wz, want);
                    added++;
                }
            }
        }
        // Resync clients and relight the lamp layer, like recarve but only at CEIL.
        var cache = level.getChunkSource();
        for (int wx = minX; wx < minX + 16; wx++) {
            for (int wz = minZ; wz < minZ + 16; wz++) {
                cache.blockChanged(pos.set(wx, CEIL_Y, wz));
            }
        }
        var engine = level.getChunkSource().getLightEngine();
        for (int wx = minX; wx < minX + 16; wx++) {
            for (int wz = minZ; wz < minZ + 16; wz++) {
                engine.checkBlock(pos.set(wx, CEIL_Y, wz));
            }
        }
        if (removed > 0 || added > 0) {
            chunk.setUnsaved(true);
        }
        return new int[]{removed, added};
    }

    private Level0Lamps() {
    }
}

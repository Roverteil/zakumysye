package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.PrefabRooms;
import net.minecraft.core.Vec3i;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;

import java.util.Optional;

import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.centeredPrefabFootprint;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isPrefabCell;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.resolvePrefabCell;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.rotatedSize;
import static com.example.backrooms.world.gen.level0.Level0Seeds.mixSeed;

/**
 * Level 0 room grid topology: spanning tree, doors, rectangles, and merges.
 * Both sides share edge slots; room rectangles depend on phase and config.
 */
public final class Level0CellMath {
    /**
     * Parent in the spanning tree: one step toward the origin along the dominant axis.
     * Every cell except (0,0) has one parent, and |x|+|z| strictly decreases along each chain.
     * This connects the grid without saved state or regions. Only (0,0) returns null.
     */
    public static long[] treeParent(int ccx, int ccz) {
        if (ccx == 0 && ccz == 0) {
            return null;
        }
        if (Math.abs(ccx) >= Math.abs(ccz)) {
            return new long[]{ccx - Integer.signum(ccx), ccz};
        }
        return new long[]{ccx, ccz - Integer.signum(ccz)};
    }

    public static boolean isTreeEdge(int ax, int az, int bx, int bz) {
        long[] pa = treeParent(ax, az);
        if (pa != null && pa[0] == bx && pa[1] == bz) {
            return true;
        }
        long[] pb = treeParent(bx, bz);
        return pb != null && pb[0] == ax && pb[1] == az;
    }

    /**
     * Door slots along an edge, offset from the cell base. Empty means the edge is closed.
     * Depends only on the seed and ordered endpoints, so both sides always agree.
     * Door positions stay fixed as regen reshuffles interiors.
     */
    public static int[] edgeSlots(long worldSeed, int ccx, int ccz, int dx, int dz) {
        int nx = ccx + dx;
        int nz = ccz + dz;
        int ax;
        int az;
        int bx;
        int bz;
        if (nx > ccx || (nx == ccx && nz > ccz)) {
            ax = ccx;
            az = ccz;
            bx = nx;
            bz = nz;
        } else {
            ax = nx;
            az = nz;
            bx = ccx;
            bz = ccz;
        }
        boolean tree = isTreeEdge(ax, az, bx, bz);
        boolean spawnEdge = Level0Layout.isSpawnCell(ax, az) && Level0Layout.isSpawnCell(bx, bz);
        RandomSource rng = RandomSource.create(
                mixSeed(worldSeed, ax, bx, 11) ^ mixSeed(worldSeed, az, bz, 77) ^ 0xD00DL);

        boolean open;
        if (tree || spawnEdge) {
            open = true;
        } else {
            open = rng.nextFloat() < cfg().extraEdgeP;
        }
        if (!open) {
            return new int[0];
        }
        // Slot centers are in [doorMargin, CELL-doorMargin); margin=2 leaves door jambs.
        int span = CELL - 2 * cfg().doorMargin;
        int p1 = cfg().doorMargin + rng.nextInt(span);
        double secondP = tree ? cfg().secondDoorTreeP : cfg().secondDoorP;
        if (rng.nextFloat() >= secondP) {
            return new int[]{p1};
        }
        for (int i = 0; i < 3; i++) {
            int p2 = cfg().doorMargin + rng.nextInt(span);
            if (Math.abs(p2 - p1) >= cfg().doorMinGap) {
                return new int[]{p1, p2};
            }
        }
        return new int[]{p1};
    }

    /**
     * Merge rooms across a short edge when G is exactly two wall columns between
     * interiors. A 3x4 door at the slot opens through a shared wall on the cell
     * boundary instead of a corridor. Neither side may be a prefab.
     * The wall sits against the E/S room and the W/N room extends to it, so
     * both sides compute the same plane. Keep the room carpet instead of pink
     * corridor flooring; the common final pass places lamps.
     * Returns [plane, o0, o1]: world wall column and transverse overlap [o0, o1).
     * Null means a regular corridor because of gap, overlap, door fit, or a prefab.
     */
    public static int[] mergeInfo(long worldSeed, int ccx, int ccz, int baseX, int baseZ,
                                   int rx0, int rz0, int rx1, int rz1, int dir, int p,
                                   java.util.function.Function<String, Integer> phaseForRoom) {
        int ncx = ccx + DIRS[dir][0];
        int ncz = ccz + DIRS[dir][1];
        int phaseN = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
        if (isPrefabCell(worldSeed, ncx, ncz, phaseN)) {
            return null; // Do not merge prefabs.
        }
        // Exclude the current prefab as well as neighboring prefabs.
        if (isPrefabCell(worldSeed, ccx, ccz, phaseForRoom.apply(Level0Layout.roomId(ccx, ccz)))) {
            return null;
        }
        int[] n = roomRectOf(worldSeed, ncx, ncz, phaseN);
        int plane;
        int o0;
        int o1;
        int dc; // Transverse center of the door in world coordinates.
        if (dir == 0) { // East: wall sits against the E room.
            if (n[0] - rx1 != 2) {
                return null;
            }
            plane = n[0] - 1;
            o0 = Math.max(rz0, n[1]);
            o1 = Math.min(rz1, n[3]);
            dc = baseZ + p;
        } else if (dir == 1) { // South: wall sits against the S room.
            if (n[1] - rz1 != 2) {
                return null;
            }
            plane = n[1] - 1;
            o0 = Math.max(rx0, n[0]);
            o1 = Math.min(rx1, n[2]);
            dc = baseX + p;
        } else if (dir == 2) { // West: wall sits against this E room.
            if (rx0 - n[2] != 2) {
                return null;
            }
            plane = rx0 - 1;
            o0 = Math.max(rz0, n[1]);
            o1 = Math.min(rz1, n[3]);
            dc = baseZ + p;
        } else { // North: wall sits against this S room.
            if (rz0 - n[3] != 2) {
                return null;
            }
            plane = rz0 - 1;
            o0 = Math.max(rx0, n[0]);
            o1 = Math.min(rx1, n[2]);
            dc = baseX + p;
        }
        if (dc - 1 < o0 || dc + 1 >= o1) {
            return null; // Door and jambs do not fit the overlap; use a regular corridor.
        }
        return new int[]{plane, o0, o1};
    }

    /**
     * Neighbor cell's room rectangle [rx0, rz0, rx1, rz1) with exclusive ends.
     * Keep RNG consumption in sync with carveCell: selection nextFloat, then b0
     * nextBoolean every time; b1 nextBoolean only in the prefab branch with
     * cfg().prefabNewChance; then dimensions. The prefab footprint is the rotated
     * registry size centered in the cell, without reading templates.
     * Used by guards, debug, and neighboring connectors. A missing template can
     * also differ from this plan: carveCell falls back to a procedural room.
     */
    public static int[] roomRectOf(long worldSeed, int ocx, int ocz, int phase) {
        int bX = ocx * CELL;
        int bZ = ocz * CELL;
        if (Level0Layout.isSpawnCell(ocx, ocz)) {
            return new int[]{bX + 1, bZ + 1, bX + CELL - 1, bZ + CELL - 1};
        }
        Level0PrefabSlices slices = Level0PrefabSlices.active(worldSeed);
        if (slices != null) {
            Level0PrefabSlices.Slice slice = slices.accepted(ocx, ocz);
            if (slice != null) {
                return slice.footprint().bounds();
            }
        }
        RandomSource r = RandomSource.create(mixSeed(worldSeed, ocx, ocz, phase));
        float f = r.nextFloat();
        boolean b0 = r.nextBoolean(); // b0: consume the rotation roll as in carveCell.
        // Same resolver as carveCell: a failed gate or disallowed tall prefab means procedural.
        Optional<PrefabRooms.Prefab> opt = resolvePrefabCell(worldSeed, ocx, ocz, phase, f);
        if (opt.isPresent()) {
            Rotation rot;
            if (cfg().prefabNewChance) {
                boolean b1 = r.nextBoolean(); // b1: prefab branch only, as in carveCell.
                rot = PrefabRooms.rotationFromBits(b0, b1);
            } else {
                rot = PrefabRooms.rotationLegacy(b0);
            }
            Vec3i size = rotatedSize(opt.get(), rot);
            // OVERCAP: use a procedural room with the same stream. b1 is already
            // consumed, exactly as in the carveCell branch before fallback.
            if (cfg().prefabFootprintAnchor
                    && (size.getX() > cfg().prefabMaxFootprint || size.getZ() > cfg().prefabMaxFootprint)) {
                // Fall through to the procedural rectangle below.
            } else if (slices == null) {
                return centeredPrefabFootprint(bX, bZ, size);
            }
        }
        int mx = 2 + r.nextInt(4);
        int mz = 2 + r.nextInt(4);
        int w = Math.min(12 + r.nextInt(13), CELL - mx - 2);
        int d = Math.min(12 + r.nextInt(13), CELL - mz - 2);
        return new int[]{bX + mx, bZ + mz, bX + mx + w, bZ + mz + d};
    }

    private Level0CellMath() {
    }
}

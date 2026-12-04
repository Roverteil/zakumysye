package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.Level0Layout;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.chunk.ChunkAccess;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.carveAir;
import static com.example.backrooms.world.gen.level0.Level0BlockOps.carveBarX;
import static com.example.backrooms.world.gen.level0.Level0BlockOps.carveBarZ;
import static com.example.backrooms.world.gen.level0.Level0CellMath.mergeInfo;
import static com.example.backrooms.world.gen.level0.Level0CellMath.roomRectOf;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.alienFootprintsExcluding;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.hitsAnyFootprint;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isPrefabCell;
import static com.example.backrooms.world.gen.level0.Level0Seeds.mixSeed;

/**
 * Level 0 corridor expansions: hall span, clipping, snapping, mouth, and stretch.
 * Planning uses the seed, coordinates, phases, and config; writes stay in this chunk.
 */
public final class Level0Halls {
    /**
     * Longitudinal hall range [h0, h1] (inclusive world coordinates).
     * roomSide is the room edge: exclusive for E/S (rx1/rz1 is outside the room),
     * inclusive for W/N (rx0/rz0 is inside). farSide is the inclusive far end
     * at the cell boundary.
     * With farInset=false: 75% neck at the room with a hall to the boundary;
     * m2 (25%) spans the full length. The room-side inset is +1 for E/S and −2
     * for W/N, leaving exactly one neck column under either edge convention.
     * Returns null for a range shorter than 3 as a safeguard; cfg().hallMinLen normally prevents it.
     */
    public static int[] hallRange(float mode, float sub, int roomSide, int farSide) {
        int lo = Math.min(roomSide, farSide);
        int hi = Math.max(roomSide, farSide);
        int h0;
        int h1;
        if (cfg().farInset) {
            // Config-backed far inset: detached, one-sided based on sub, or full.
            boolean roomAtLo = roomSide <= farSide;
            if (mode < 0.50f) {
                h0 = lo + 1;
                h1 = hi - 1;
            } else if (mode < 0.75f) {
                if (sub < 0.5f) {
                    h0 = roomAtLo ? lo + 1 : lo;
                    h1 = roomAtLo ? hi : hi - 1;
                } else {
                    h0 = roomAtLo ? lo : lo + 1;
                    h1 = roomAtLo ? hi - 1 : hi;
                }
            } else {
                h0 = lo;
                h1 = hi;
            }
        } else {
            // Inset only at the room; the far end always reaches the boundary.
            // Orient by roomSide: exclusive for E/S (room on the low side),
            // inclusive for W/N (room on the high side).
            if (roomSide <= farSide) {
                h0 = mode < 0.75f ? lo + 1 : lo;
                h1 = hi;
            } else {
                h0 = lo;
                h1 = mode < 0.75f ? hi - 2 : hi;
            }
        }
        if (h1 - h0 < 3) {
            return null;
        }
        return new int[]{h0, h1};
    }

    /**
     * Flared mouth: if the facing room starts exactly one row past the hall tip
     * and is wider than the hall, return the transverse world range [lo, hi) that
     * widens the tip to the room's width. The mouth is one row deep.
     * Returns null if there is no adjacency or widening, the facing room is a prefab,
     * or the mouth intersects another claimed prefab footprint.
     */
    public static int[] mouthRow(long worldSeed, int ccx, int ccz, int dir,
                                  int tip, int s0, int s1, boolean alongAxis,
                                  java.util.function.Function<String, Integer> phaseForRoom) {
        int ncx = ccx + DIRS[dir][0];
        int ncz = ccz + DIRS[dir][1];
        int phaseN = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
        if (isPrefabCell(worldSeed, ncx, ncz, phaseN)) {
            return null; // Do not widen into prefabs.
        }
        int[] n = roomRectOf(worldSeed, ncx, ncz, phaseN);
        int lo;
        int hi;
        if (alongAxis) { // E/W: tip column at x=tip, facing room width along Z.
            if (dir == 0 ? n[0] != tip + 1 : n[2] != tip) {
                return null;
            }
            lo = n[1];
            hi = n[3];
        } else { // S/N: tip row at z=tip, facing room width along X.
            if (dir == 1 ? n[1] != tip + 1 : n[3] != tip) {
                return null;
            }
            lo = n[0];
            hi = n[2];
        }
        if (lo >= s0 && hi <= s1 + 1) {
            return null; // The room is narrower than the hall span, so no flare.
        }
        // The mouth must not cut a prefab extending beyond its owner cell.
        int mx0 = alongAxis ? tip : lo;
        int mx1 = alongAxis ? tip : hi - 1;
        int mz0 = alongAxis ? lo : tip;
        int mz1 = alongAxis ? hi - 1 : tip;
        if (!alienFootprintsExcluding(worldSeed, mx0, mz0, mx1, mz1,
                phaseForRoom, ccx, ccz, ncx, ncz).isEmpty()) {
            return null;
        }
        return new int[]{lo, hi};
    }

    /**
     * Stretch the hall toward the exit if at least two neck rows separate the tip
     * from the facing room (G ≥ 3). If guards allow it, widen to the hall span
     * through face−2, leaving exactly one neck row. Returns inclusive world range
     * [r0, r1], or null. The mouth handles G == 1; G == 2 already leaves one row.
     * Return null for a facing prefab or any overlap with rooms other than the two ends.
     * Symmetric and idempotent: both sides of the edge compute the same plan.
     */
    public static int[] stretchRows(long worldSeed, int ccx, int ccz, int dir,
                                     int tip, int s0, int s1, boolean alongAxis,
                                     java.util.function.Function<String, Integer> phaseForRoom) {
        int ncx = ccx + DIRS[dir][0];
        int ncz = ccz + DIRS[dir][1];
        int phaseN = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
        if (isPrefabCell(worldSeed, ncx, ncz, phaseN)) {
            return null;
        }
        int[] n = roomRectOf(worldSeed, ncx, ncz, phaseN);
        int r0;
        int r1;
        if (alongAxis) { // E/W: rows indexed by X.
            if (dir == 0) {
                if (n[0] < tip + 3) {
                    return null;
                }
                r0 = tip + 1;
                r1 = n[0] - 2;
            } else {
                if (n[2] > tip - 2) {
                    return null;
                }
                r0 = n[2] + 1;
                r1 = tip - 1;
            }
        } else { // S/N: rows indexed by Z.
            if (dir == 1) {
                if (n[1] < tip + 3) {
                    return null;
                }
                r0 = tip + 1;
                r1 = n[1] - 2;
            } else {
                if (n[3] > tip - 2) {
                    return null;
                }
                r0 = n[3] + 1;
                r1 = tip - 1;
            }
        }
        // Guard: carve only in the facing cell; stop at other interiors.
        int qx0 = alongAxis ? r0 : s0;
        int qx1 = alongAxis ? r1 : s1;
        int qz0 = alongAxis ? s0 : r0;
        int qz1 = alongAxis ? s1 : r1;
        // roomRectOf for a procedural cell does not see another prefab overhanging it.
        if (!alienFootprintsExcluding(worldSeed, qx0, qz0, qx1, qz1,
                phaseForRoom, ccx, ccz, ncx, ncz).isEmpty()) {
            return null;
        }
        for (int ox = Math.floorDiv(qx0, CELL); ox <= Math.floorDiv(qx1, CELL); ox++) {
            for (int oz = Math.floorDiv(qz0, CELL); oz <= Math.floorDiv(qz1, CELL); oz++) {
                if ((ox == ccx && oz == ccz) || (ox == ncx && oz == ncz)) {
                    continue;
                }
                int[] o = roomRectOf(worldSeed, ox, oz,
                        phaseForRoom.apply(Level0Layout.roomId(ox, oz)));
                if (o[0] <= qx1 && o[2] - 1 >= qx0 && o[1] <= qz1 && o[3] - 1 >= qz0) {
                    return null;
                }
            }
        }
        return new int[]{r0, r1};
    }

    /**
     * Widen the carved neck over hallRange to the transverse hallSpan.
     * The mouth keeps the room floor; stretch uses the connector floor.
     * Apply each extension only if the geometry guards allow it.
     *
     * @param along0 along1 longitudinal hall range (inclusive world coordinates)
     * @param across0 across1 3-block neck bounds (inclusive world coordinates)
     * @param alongAxis true for an X-axis corridor (east/west), false for Z (south/north)
     */
    public static void widenHall(ChunkAccess chunk, int minX, int minZ, long worldSeed, String style,
                                  int ccx, int ccz, int dir, int p,
                                  int along0, int along1, int across0, int across1, boolean alongAxis,
                                  java.util.function.Function<String, Integer> phaseForRoom) {
        int a0 = Math.min(along0, along1);
        int a1 = Math.max(along0, along1);
        int[] span = hallSpan(worldSeed, ccx, ccz, dir, p,
                along0, along1, across0, across1, alongAxis, phaseForRoom);
        if (span == null) {
            return; // Neighboring walls clipped away the hall; leave the neck.
        }
        int tip = (dir == 0 || dir == 1) ? a1 : a0; // Far row of the hall.
        int[] mouth = mouthRow(worldSeed, ccx, ccz, dir, tip, span[0], span[1],
                alongAxis, phaseForRoom);
        int[] stretch = stretchRows(worldSeed, ccx, ccz, dir, tip, span[0], span[1],
                alongAxis, phaseForRoom);
        if (alongAxis) {
            carveBarX(chunk, minX, minZ, style, a0, a1, span[0], span[1]);
            if (mouth != null) {
                // Keep the room carpet so the mouth reads as part of the room
                // doorway, not an extra corridor segment.
                carveAir(chunk, minX, minZ, tip, tip, mouth[0], mouth[1] - 1);
            }
            if (stretch != null) {
                carveBarX(chunk, minX, minZ, style, stretch[0], stretch[1], span[0], span[1]);
            }
        } else {
            carveBarZ(chunk, minX, minZ, style, span[0], span[1], a0, a1);
            if (mouth != null) {
                // Keep the room floor as above.
                carveAir(chunk, minX, minZ, mouth[0], mouth[1] - 1, tip, tip);
            }
            if (stretch != null) {
                carveBarZ(chunk, minX, minZ, style, span[0], span[1], stretch[0], stretch[1]);
            }
        }
    }

    /**
     * Returns the inclusive transverse world span with snap flags,
     * [s0, s1, snapLo, snapHi], or null if the hall collapsed.
     * Shared by generation and `debug geom`; do not duplicate this calculation.
     */
    public static int[] hallSpan(long worldSeed, int ccx, int ccz, int dir, int p,
                          int along0, int along1, int across0, int across1, boolean alongAxis,
                          java.util.function.Function<String, Integer> phaseForRoom) {
        int len = Math.abs(along1 - along0);
        RandomSource wr = RandomSource.create(
                mixSeed(worldSeed, ccx * 4 + dir, ccz, 0xA11) ^ mixSeed(p, len, dir, 7));
        int extA = taperedHallExt(wr);
        int extB = taperedHallExt(wr);
        return fitHallSpan(worldSeed, ccx, ccz, dir, p, phaseForRoom,
                Math.min(along0, along1), Math.max(along0, along1),
                Math.min(across0, across1) - extA, Math.max(across0, across1) + extB, alongAxis);
    }

    /**
     * Hall extension width per side: equal weight for 0-8, then a linear decline
     * for 9-12 with weights 25,22,19,16 (step −3 from 28). One RNG roll.
     * Weights: 0-8 total 9×28=252; 9-12 total 25+22+19+16=82; grand total 334.
     * halls.maxExt caps the width. The default 12 preserves the distribution;
     * lower values fold the tail into maxExt without changing the RNG stream.
     */
    public static int taperedHallExt(RandomSource r) {
        int v = r.nextInt(334);
        int ext;
        if (v < 9 * 28) {
            ext = v / 28; // 0..8
        } else {
            v -= 9 * 28;
            if (v < 25) {
                ext = 9;
            } else {
                v -= 25;
                if (v < 22) {
                    ext = 10;
                } else {
                    v -= 22;
                    ext = v < 19 ? 11 : 12;
                }
            }
        }
        return Math.min(ext, cfg().hallMaxExt);
    }

    /**
     * Fit the transverse hall span in two passes.
     * Clip with chance cfg().hallClipP per neighboring room that the hall could
     * cut into, preserving its one-block wall.
     * Snap each edge toward the nearest procedural room within snapReach,
     * leaving exactly one wall block. Never snap to prefabs or past the nearest
     * room. Edges outside snapReach stay unchanged.
     * Returns [s0, s1, snapLo, snapHi] or null if the hall collapsed.
     */
    public static int[] fitHallSpan(long worldSeed, int ccx, int ccz, int dir, int p,
                                     java.util.function.Function<String, Integer> phaseForRoom,
                                     int a0, int a1, int w0, int w1, boolean alongAxis) {
        int s0 = Math.min(w0, w1);
        int s1 = Math.max(w0, w1);
        // Inclusive hall rectangle in world coordinates, for looking up neighboring cells.
        int hx0 = alongAxis ? a0 : s0;
        int hx1 = alongAxis ? a1 : s1;
        int hz0 = alongAxis ? s0 : a0;
        int hz1 = alongAxis ? s1 : a1;
        // Other prefabs can overhang procedural cells where isPrefabCell=false.
        // alienFootprintsExcluding excludes the owner cells at both ends.
        int ncx = ccx + DIRS[dir][0];
        int ncz = ccz + DIRS[dir][1];
        java.util.List<int[]> aliens = alienFootprintsExcluding(
                worldSeed, hx0, hz0, hx1, hz1, phaseForRoom, ccx, ccz, ncx, ncz);
        // Fixed traversal order keeps clipping and snapping deterministic.
        for (int ox = Math.floorDiv(hx0, CELL); ox <= Math.floorDiv(hx1, CELL); ox++) {
            for (int oz = Math.floorDiv(hz0, CELL); oz <= Math.floorDiv(hz1, CELL); oz++) {
                if (ox == ccx && oz == ccz) {
                    continue; // The hall intentionally joins its own room.
                }
                int phaseN = phaseForRoom.apply(Level0Layout.roomId(ox, oz));
                if (cfg().prefabFootprintAnchor && isPrefabCell(worldSeed, ox, oz, phaseN)) {
                    continue; // Skip prefab owner cells; aliens handles overhangs below.
                }
                int[] r = roomRectOf(worldSeed, ox, oz, phaseN);
                int rAx0;
                int rAx1;
                int rLat0;
                int rLat1;
                if (alongAxis) {
                    rAx0 = r[0];
                    rAx1 = r[2] - 1;
                    rLat0 = r[1];
                    rLat1 = r[3] - 1;
                } else {
                    rAx0 = r[1];
                    rAx1 = r[3] - 1;
                    rLat0 = r[0];
                    rLat1 = r[2] - 1;
                }
                if (a1 < rAx0 || a0 > rAx1) {
                    continue; // No longitudinal overlap, so the wall is safe.
                }
                if (s1 < rLat0 || s0 > rLat1) {
                    continue; // The hall does not reach the room across this axis.
                }
                float roll = RandomSource.create(
                        mixSeed(worldSeed, ox * 3 + 1, oz * 3 + 2, 700 + dir * 32 + p)
                                ^ mixSeed(worldSeed, ccx, ccz, p)).nextFloat();
                if (roll >= cfg().hallClipP) {
                    continue;
                }
                if (s1 >= rLat0 && s1 <= rLat1) {
                    s1 = rLat0 - 2; // Preserve the original wall at rLat0-1.
                } else if (s0 >= rLat0 && s0 <= rLat1) {
                    s0 = rLat1 + 2; // Preserve the original wall at rLat1+1.
                }
                // Otherwise the room is wholly inside the span; its wall cannot be preserved.
            }
        }
        // Clip against other prefab footprints without rolling; mouth/stretch check their own areas.
        for (int[] fp : aliens) {
            int rAx0 = alongAxis ? fp[0] : fp[1];
            int rAx1 = alongAxis ? fp[2] - 1 : fp[3] - 1;
            int rLat0 = alongAxis ? fp[1] : fp[0];
            int rLat1 = alongAxis ? fp[3] - 1 : fp[2] - 1;
            if (a1 < rAx0 || a0 > rAx1) {
                continue;
            }
            if (s1 < rLat0 || s0 > rLat1) {
                continue;
            }
            if (s1 >= rLat0 && s1 <= rLat1) {
                s1 = rLat0 - 2;
            } else if (s0 >= rLat0 && s0 <= rLat1) {
                s0 = rLat1 + 2;
            }
        }
        if (s0 > s1) {
            return null;
        }
        // Snap: extend edges toward nearby procedural rooms.
        int snapLo = 0;
        int snapHi = 0;
        // Search out to cfg().snapReach beyond each edge; keep the longitudinal range.
        int qx0 = alongAxis ? a0 : s0 - cfg().snapReach;
        int qx1 = alongAxis ? a1 : s1 + cfg().snapReach;
        int qz0 = alongAxis ? s0 - cfg().snapReach : a0;
        int qz1 = alongAxis ? s1 + cfg().snapReach : a1;
        int bestLoGap = Integer.MAX_VALUE;
        int bestLoTarget = s0;
        int bestHiGap = Integer.MAX_VALUE;
        int bestHiTarget = s1;
        for (int ox = Math.floorDiv(qx0, CELL); ox <= Math.floorDiv(qx1, CELL); ox++) {
            for (int oz = Math.floorDiv(qz0, CELL); oz <= Math.floorDiv(qz1, CELL); oz++) {
                if (ox == ccx && oz == ccz) {
                    continue; // The hall already meets its own room.
                }
                int phaseN = phaseForRoom.apply(Level0Layout.roomId(ox, oz));
                if (isPrefabCell(worldSeed, ox, oz, phaseN)) {
                    continue; // Leave unique rooms untouched.
                }
                int[] r = roomRectOf(worldSeed, ox, oz, phaseN);
                // A prefab overhang covers the candidate; do not snap into it.
                if (!aliens.isEmpty() && hitsAnyFootprint(aliens, r[0], r[1], r[2] - 1, r[3] - 1)) {
                    continue;
                }
                int rLat0;
                int rLat1;
                boolean alongOverlap;
                if (alongAxis) {
                    alongOverlap = !(a1 < r[0] || a0 > r[2] - 1);
                    rLat0 = r[1];
                    rLat1 = r[3] - 1;
                } else {
                    alongOverlap = !(a1 < r[1] || a0 > r[3] - 1);
                    rLat0 = r[0];
                    rLat1 = r[2] - 1;
                }
                if (!alongOverlap) {
                    continue; // The hall runs past the room.
                }
                if (rLat1 < s0) {
                    int gap = s0 - rLat1; // The room lies entirely on the low side.
                    if (gap >= 2 && gap <= cfg().snapReach && gap < bestLoGap) {
                        bestLoGap = gap;
                        bestLoTarget = rLat1 + 2; // Leave one wall block at rLat1+1.
                    }
                } else if (rLat0 > s1) {
                    int gap = rLat0 - s1; // The room lies entirely on the high side.
                    if (gap >= 2 && gap <= cfg().snapReach && gap < bestHiGap) {
                        bestHiGap = gap;
                        bestHiTarget = rLat0 - 2; // Leave one wall block at rLat0-1.
                    }
                }
                // Otherwise they overlap: leave the existing join or clip alone.
            }
        }
        if (bestLoGap != Integer.MAX_VALUE && bestLoTarget < s0) {
            s0 = bestLoTarget;
            snapLo = 1;
        }
        if (bestHiGap != Integer.MAX_VALUE && bestHiTarget > s1) {
            s1 = bestHiTarget;
            snapHi = 1;
        }
        if (s0 > s1) {
            return null;
        }
        return new int[]{s0, s1, snapLo, snapHi};
    }

    private Level0Halls() {
    }

    /**
     * Slot geometry shared by carving, debug, columns, and lamps.
     * Each caller computes its own plan; stages do not share a cache.
     */
    public static final class ConnectorPlan {
        /** Direction and slot. */
        public final int dir, p;
        /** Room edge, far end at boundary+1, and transverse neck bounds. */
        public final int roomSide, farSide, ac0, ac1;
        /** True if the corridor runs along X, otherwise Z. */
        public final boolean axis;
        /** Merge: a shared wall replaces the corridor; no further geometry applies. */
        public final boolean merged;
        /** Short edge: only a neck, no hall. */
        public final boolean shortNeck;
        /** Hall mode rolls; sub is consumed even with farInset=false. */
        public final float mode, sub;
        /** Longitudinal hall range, or null if absent. */
        public final int[] range;
        /** Hall mode index 0/1/2 for debug output. */
        public final int m;
        /** Transverse span and snap flags, or null if the hall collapsed. */
        public final int[] span;
        /** Far row at the boundary. */
        public final int tip;
        /** Mouth and stretch, each null if absent. */
        public final int[] mouth, stretch;
        /** Entry dogleg when the slot misses its own room. */
        public final boolean dog;
        /** Neighbor across the edge. */
        public final int ncx, ncz;
        /** Canonical edge endpoints (A to B east/south) and phases in that order. */
        public final int ax, az, bx, bz, phaseA, phaseB;

        ConnectorPlan(int dir, int p, int roomSide, int farSide, int ac0, int ac1,
                      boolean axis, boolean merged, boolean shortNeck,
                      float mode, float sub, int[] range, int m, int[] span, int tip,
                      int[] mouth, int[] stretch, boolean dog,
                      int ncx, int ncz, int ax, int az, int bx, int bz, int phaseA, int phaseB) {
            this.dir = dir;
            this.p = p;
            this.roomSide = roomSide;
            this.farSide = farSide;
            this.ac0 = ac0;
            this.ac1 = ac1;
            this.axis = axis;
            this.merged = merged;
            this.shortNeck = shortNeck;
            this.mode = mode;
            this.sub = sub;
            this.range = range;
            this.m = m;
            this.span = span;
            this.tip = tip;
            this.mouth = mouth;
            this.stretch = stretch;
            this.dog = dog;
            this.ncx = ncx;
            this.ncz = ncz;
            this.ax = ax;
            this.az = az;
            this.bx = bx;
            this.bz = bz;
            this.phaseA = phaseA;
            this.phaseB = phaseB;
        }
    }

    /**
     * Plan a connector from (seed, cell, rect, phase, direction, slot), current
     * config, and neighboring phases. No world block reads.
     * Gate order: merge, short edge, range, span, mouth/stretch.
     */
    public static ConnectorPlan planConnector(long worldSeed, int ccx, int ccz,
                                              int baseX, int baseZ,
                                              int rx0, int rz0, int rx1, int rz1,
                                              int phase, int dir, int p,
                                              java.util.function.Function<String, Integer> phaseForRoom) {
        int roomSide;
        int farSide;
        int ac0;
        int ac1;
        boolean axis;
        if (dir == 0) {
            roomSide = rx1;
            farSide = baseX + CELL + 1;
            ac0 = baseZ + p - 1;
            ac1 = baseZ + p + 1;
            axis = true;
        } else if (dir == 1) {
            roomSide = rz1;
            farSide = baseZ + CELL + 1;
            ac0 = baseX + p - 1;
            ac1 = baseX + p + 1;
            axis = false;
        } else if (dir == 2) {
            roomSide = rx0;
            farSide = baseX - 1;
            ac0 = baseZ + p - 1;
            ac1 = baseZ + p + 1;
            axis = true;
        } else {
            roomSide = rz0;
            farSide = baseZ - 1;
            ac0 = baseX + p - 1;
            ac1 = baseX + p + 1;
            axis = false;
        }
        int ncx = ccx + DIRS[dir][0];
        int ncz = ccz + DIRS[dir][1];
        // Canonical endpoints, as in edgeSlots/hallLampMode: A to B east/south.
        int ax, az, bx, bz, phaseA, phaseB;
        if (ncx > ccx || (ncx == ccx && ncz > ccz)) {
            ax = ccx;
            az = ccz;
            bx = ncx;
            bz = ncz;
            phaseA = phase;
            phaseB = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
        } else {
            ax = ncx;
            az = ncz;
            bx = ccx;
            bz = ccz;
            phaseA = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
            phaseB = phase;
        }
        // Entry dogleg when the slot misses its own room, as in buildConnector.
        int[] r = new int[]{rx0, rz0, rx1, rz1};
        boolean dog;
        if (dir == 0 || dir == 2) {
            int azSlot = baseZ + p;
            dog = azSlot + 1 < r[1] || azSlot - 1 > r[3] - 1;
        } else {
            int awSlot = baseX + p;
            dog = awSlot + 1 < r[0] || awSlot - 1 > r[2] - 1;
        }
        boolean merged = mergeInfo(worldSeed, ccx, ccz, baseX, baseZ,
                rx0, rz0, rx1, rz1, dir, p, phaseForRoom) != null;
        boolean shortNeck = Math.abs(farSide - roomSide) <= cfg().hallMinLen;
        float mode = 0, sub = 0;
        int[] range = null;
        int m = 0;
        int[] span = null;
        int tip = 0;
        int[] mouth = null;
        int[] stretch = null;
        if (!merged && !shortNeck) {
            // Always consume two rolls, even if sub is unused.
            RandomSource mr = RandomSource.create(mixSeed(worldSeed, ccx * 4 + dir, ccz, 500 + p));
            mode = mr.nextFloat();
            sub = mr.nextFloat();
            range = hallRange(mode, sub, roomSide, farSide);
            m = cfg().farInset
                    ? (mode < 0.50f ? 0 : (mode < 0.75f ? 1 : 2))
                    : (mode < 0.75f ? 0 : 2);
            if (range != null) {
                span = hallSpan(worldSeed, ccx, ccz, dir, p,
                        range[0], range[1], ac0, ac1, axis, phaseForRoom);
                if (span != null) {
                    tip = (dir == 0 || dir == 1) ? range[1] : range[0];
                    mouth = mouthRow(worldSeed, ccx, ccz, dir,
                            tip, span[0], span[1], axis, phaseForRoom);
                    stretch = stretchRows(worldSeed, ccx, ccz, dir,
                            tip, span[0], span[1], axis, phaseForRoom);
                }
            }
        }
        return new ConnectorPlan(dir, p, roomSide, farSide, ac0, ac1, axis,
                merged, shortNeck, mode, sub, range, m, span, tip, mouth, stretch, dog,
                ncx, ncz, ax, az, bx, bz, phaseA, phaseB);
    }
}

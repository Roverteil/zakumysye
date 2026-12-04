package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.level0.Level0Partitions.PartitionLayout;

import static com.example.backrooms.world.gen.level0.Level0CellMath.edgeSlots;
import static com.example.backrooms.world.gen.level0.Level0CellMath.mergeInfo;
import static com.example.backrooms.world.gen.level0.Level0CellMath.roomRectOf;
import static com.example.backrooms.world.gen.level0.Level0CellMath.treeParent;
import static com.example.backrooms.world.gen.level0.Level0Columns.buildColumnComponents;
import static com.example.backrooms.world.gen.level0.Level0Columns.collectHallBodies;
import static com.example.backrooms.world.gen.level0.Level0Columns.columnSuffixForSlot;
import static com.example.backrooms.world.gen.level0.Level0Columns.ColumnComponent;
import static com.example.backrooms.world.gen.level0.Level0Columns.HallBody;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Halls.ConnectorPlan;
import static com.example.backrooms.world.gen.level0.Level0Halls.planConnector;
import static com.example.backrooms.world.gen.level0.Level0Lamps.hallLampMode;
import static com.example.backrooms.world.gen.level0.Level0Lamps.lampModeLetter;
import static com.example.backrooms.world.gen.level0.Level0Lamps.roomLampMode;
import static com.example.backrooms.world.gen.level0.Level0Partitions.computePartitions;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.describePrefab;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isInternalFootprintEdge;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isPrefabCell;

/**
 * Level 0 diagnostic strings for {@code /backrooms debug}.
 * Uses generation plans; output does not reflect block-state checks for backing
 * or trim, or stale terrain. Column components come from a local 3x3 sample.
 */
public final class Level0Debug {
    /**
     * Partition string for `debug geom`. Uses computePartitions, just like
     * generation, so the plans stay in sync. Offsets are relative to the cell base.
     */
    public static String describePartitions(long worldSeed, int ccx, int ccz, int phase,
                                     int[] r, int baseX, int baseZ) {
        if (!cfg().partitionsEnabled) {
            return "part=off";
        }
        if (isPrefabCell(worldSeed, ccx, ccz, phase)) {
            return "part=skip-prefab";
        }
        PartitionLayout pl = computePartitions(worldSeed, ccx, ccz, phase, r[0], r[1], r[2], r[3]);
        if (pl == null) {
            return "part=none";
        }
        StringBuilder sb = new StringBuilder("part=");
        sb.append("NS");
        if (pl.nsX.length == 0) {
            sb.append('-');
        } else {
            sb.append('[');
            for (int i = 0; i < pl.nsX.length; i++) {
                if (i > 0) {
                    sb.append('+');
                }
                int xoff = pl.nsX[i] - baseX;
                sb.append(xoff);
                for (int[] p : pl.passes) {
                    if (p[0] == 1 && p[1] == pl.nsX[i]) {
                        sb.append("(p").append(p[2] - baseZ).append("..").append(p[3] - baseZ).append(')');
                    }
                }
                for (int[] l : pl.lows) {
                    if (l[0] == 1 && l[1] == pl.nsX[i]) {
                        sb.append("(l").append(l[2] - baseZ).append("..").append(l[3] - baseZ)
                                .append('h').append(l[4]).append(')');
                    }
                }
                for (int[] dc : pl.decors) {
                    if (dc[0] == 1 && dc[1] == pl.nsX[i]) {
                        sb.append("(d").append(dc[2] - baseZ).append("..").append(dc[3] - baseZ).append(')');
                    }
                }
            }
            sb.append(']');
        }
        sb.append("EW");
        if (pl.ewZ.length == 0) {
            sb.append('-');
        } else {
            sb.append('[');
            for (int i = 0; i < pl.ewZ.length; i++) {
                if (i > 0) {
                    sb.append('+');
                }
                int zoff = pl.ewZ[i] - baseZ;
                sb.append(zoff);
                for (int[] p : pl.passes) {
                    if (p[0] == 0 && p[1] == pl.ewZ[i]) {
                        sb.append("(p").append(p[2] - baseX).append("..").append(p[3] - baseX).append(')');
                    }
                }
                for (int[] l : pl.lows) {
                    if (l[0] == 0 && l[1] == pl.ewZ[i]) {
                        sb.append("(l").append(l[2] - baseX).append("..").append(l[3] - baseX)
                                .append('h').append(l[4]).append(')');
                    }
                }
                for (int[] dc : pl.decors) {
                    if (dc[0] == 0 && dc[1] == pl.ewZ[i]) {
                        sb.append("(d").append(dc[2] - baseX).append("..").append(dc[3] - baseX).append(')');
                    }
                }
            }
            sb.append(']');
        }
        return sb.toString();
    }

    /**
     * Plan for `debug geom`; X/Z are offsets from the cell base.
     * rect=[x0,z0..x1,z1) is the interior, with exclusive upper bounds.
     * p=N is the slot center in [doorMargin, CELL-doorMargin); =in is an internal footprint edge.
     * =door is a shared wall at G==2; =neck is a short 3x4 neck;
     * =clipped(mX) means the hall collapsed but the neck remains.
     * With farInset=false: m0 leaves an entry neck row (75%), m2 spans the length (25%).
     * With farInset=true: m0 detached, m1 one-sided, m2 full.
     * [lo..hi] is the inclusive transverse span; snapLo/Hi marks an edge snapped to a room.
     * +mouth is a widened end row with room flooring; +stretch extends to face-2;
     * +dog is a dogleg to a slot that misses the room.
     * +tail0/1 is a short tail; +over overlaps the facing room;
     * +tailNguard means a guard canceled stretch; +TAIL2!guard marks an unwanted
     * two-row tail (report seed, geom, and coordinates); +tailNprefab is a tail to a prefab.
     * W/N may show =neck while the facing E/S builds mouth/stretch.
     * +colNr[fgG,..] means N column rows, f footprint side length, G gap;
     * e.g. +col2r[2g3,2g3]. If absent, no columns are planned.
     * lamps=R&lt;x&gt; and &lt;DIR&gt;&lt;p&gt;=&lt;x&gt;: n normal rolls, D dark,
     * B broken, T traps, m merge (rooms own the lamps).
     * part=off/skip-prefab/none or NS[x..]EW[z..]; pA..B passage (passW),
     * lA..BhH low wall at absolute Y=H, dA..B trim at WALL_MIN_Y.
     * A/B are inclusive; x/z are wall coordinates for the respective orientations.
     */
    public static String describeGeom(long worldSeed, int ccx, int ccz, int phase,
                                      java.util.function.Function<String, Integer> phaseForRoom) {
        int baseX = ccx * CELL;
        int baseZ = ccz * CELL;
        int[] r = roomRectOf(worldSeed, ccx, ccz, phase);
        StringBuilder sb = new StringBuilder();
        sb.append("rect=[").append(r[0] - baseX).append(',').append(r[1] - baseZ)
                .append("..").append(r[2] - baseX).append(',').append(r[3] - baseZ).append(']');
        sb.append(" prefab=[").append(describePrefab(worldSeed, ccx, ccz, phase)).append(']');
        sb.append(' ').append(describePartitions(worldSeed, ccx, ccz, phase, r, baseX, baseZ));
        // Compute hall bodies and column components once per cell, not per slot,
        // to avoid 8× the work on the server thread during a debug command.
        java.util.List<ColumnComponent> colComps = java.util.Collections.emptyList();
        if (cfg().columnsEnabled) {
            java.util.List<HallBody> colBodies =
                    collectHallBodies(worldSeed, ccx - 1, ccx + 1, ccz - 1, ccz + 1, phaseForRoom);
            if (!colBodies.isEmpty()) {
                colComps = buildColumnComponents(worldSeed, colBodies, phaseForRoom);
            }
        }
        String[] names = {"E", "S", "W", "N"};
        for (int d = 0; d < 4; d++) {
            sb.append(' ').append(names[d]).append(':');
            if (isInternalFootprintEdge(worldSeed, ccx, ccz, d, phase, phaseForRoom)) {
                sb.append("=in"); // Internal edge of a claimed footprint.
                continue;
            }
            int[] slots = edgeSlots(worldSeed, ccx, ccz, DIRS[d][0], DIRS[d][1]);
            if (slots.length == 0) {
                sb.append('x');
                continue;
            }
            for (int p : slots) {
                ConnectorPlan plan = planConnector(worldSeed, ccx, ccz, baseX, baseZ,
                        r[0], r[1], r[2], r[3], phase, d, p, phaseForRoom);
                sb.append(" p=").append(p);
                boolean axis = plan.axis;
                if (plan.merged) {
                    sb.append("=door");
                    continue;
                }
                if (plan.shortNeck) {
                    sb.append("=neck");
                    if (plan.dog) {
                        sb.append("+dog");
                    }
                    continue;
                }
                int[] range = plan.range;
                int m = plan.m;
                if (range == null) {
                    sb.append("=neck"); // Defensive fallback; unreachable with L>5.
                    if (plan.dog) {
                        sb.append("+dog");
                    }
                    continue;
                }
                int[] span = plan.span;
                if (span == null) {
                    sb.append("=clipped(m").append(m).append(')');
                    if (plan.dog) {
                        sb.append("+dog");
                    }
                    continue;
                }
                int lo = axis ? baseZ : baseX;
                sb.append("=m").append(m).append('[')
                        .append(span[0] - lo).append("..").append(span[1] - lo);
                if (span[2] != 0 || span[3] != 0) {
                    sb.append(" snap").append(span[2] != 0 ? "Lo" : "")
                            .append(span[3] != 0 ? "Hi" : "");
                }
                int tip = plan.tip;
                boolean hasMouth = plan.mouth != null;
                boolean hasStretch = plan.stretch != null;
                boolean dog = plan.dog;
                if (hasMouth) {
                    sb.append("+mouth");
                }
                if (hasStretch) {
                    sb.append("+stretch");
                }
                if (dog) {
                    sb.append("+dog");
                }
                if (!hasMouth && !hasStretch) {
                    // Tail without mouth/stretch: number of narrow rows between
                    // the hall tip and the facing room. face is exclusive:
                    // E/S: tail = face-tip-1; W/N: tail = tip-face+1.
                    int ncx = ccx + DIRS[d][0];
                    int ncz = ccz + DIRS[d][1];
                    int phaseN = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
                    boolean prefabN = isPrefabCell(worldSeed, ncx, ncz, phaseN);
                    int[] n = roomRectOf(worldSeed, ncx, ncz, phaseN);
                    int tail;
                    if (d == 0) {
                        tail = n[0] - tip - 1;
                    } else if (d == 1) {
                        tail = n[1] - tip - 1;
                    } else if (d == 2) {
                        tail = tip - n[2] + 1;
                    } else {
                        tail = tip - n[3] + 1;
                    }
                    if (tail < 0) {
                        sb.append("+over");
                    } else if (tail <= 1) {
                        sb.append("+tail").append(tail);
                    } else if (prefabN) {
                        sb.append("+tail").append(tail).append("prefab");
                    } else if (tail == 2) {
                        sb.append("+TAIL2!guard");
                    } else {
                        sb.append("+tail").append(tail).append("guard");
                    }
                }
                sb.append(columnSuffixForSlot(colComps, ccx, ccz, d, p));
                sb.append(']');
            }
        }
        sb.append(' ').append(describeLampModes(worldSeed, ccx, ccz, phase, phaseForRoom, r, baseX, baseZ));
        return sb.toString();
    }

    /**
     * Cell lamp modes for `debug geom`: `lamps=R<x>` is the room mode, followed by
     * edge slots `<DIR><p>=<x>` (`m` means a merge whose lamps belong to the rooms).
     * n means normal rolls, D dark (no lamps), B all broken, T all traps.
     * Uses roomLampMode/hallLampMode, just like generation.
     * Example: `lamps=Rn E14=n S9=T`.
     */
    public static String describeLampModes(long worldSeed, int ccx, int ccz, int phase,
                                    java.util.function.Function<String, Integer> phaseForRoom,
                                    int[] r, int baseX, int baseZ) {
        if (!cfg().lampSpaceModes) {
            return "lamps=off";
        }
        StringBuilder lb = new StringBuilder("lamps=R")
                .append(lampModeLetter(roomLampMode(worldSeed, ccx, ccz, phase)));
        String[] names = {"E", "S", "W", "N"};
        for (int d = 0; d < 4; d++) {
            int[] slots = edgeSlots(worldSeed, ccx, ccz, DIRS[d][0], DIRS[d][1]);
            if (slots.length == 0) {
                continue;
            }
            int ncx = ccx + DIRS[d][0];
            int ncz = ccz + DIRS[d][1];
            int ax;
            int az;
            int bx;
            int bz;
            int phaseA;
            int phaseB;
            if (ncx > ccx || (ncx == ccx && ncz > ccz)) {
                ax = ccx;
                az = ccz;
                bx = ncx;
                bz = ncz;
                phaseA = phaseForRoom.apply(Level0Layout.roomId(ccx, ccz));
                phaseB = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
            } else {
                ax = ncx;
                az = ncz;
                bx = ccx;
                bz = ccz;
                phaseA = phaseForRoom.apply(Level0Layout.roomId(ncx, ncz));
                phaseB = phaseForRoom.apply(Level0Layout.roomId(ccx, ccz));
            }
            lb.append(' ').append(names[d]);
            for (int p : slots) {
                lb.append(p).append('=');
                if (mergeInfo(worldSeed, ccx, ccz, baseX, baseZ,
                        r[0], r[1], r[2], r[3], d, p, phaseForRoom) != null) {
                    lb.append('m');
                } else {
                    lb.append(lampModeLetter(hallLampMode(worldSeed, ax, az, bx, bz, p, phaseA, phaseB)));
                }
            }
        }
        return lb.toString();
    }

    /**
     * Cell string for /backrooms debug room: spanning-tree parent and edges/slots
     * (slots are cell offsets). In a corridor this reports the cell containing the
     * block (per cellOf), not the corridor's owner.
     * `prefab=[...]` is the claimed NBT (`-` for procedural/spawn); `=in` is an internal footprint edge.
     */
    public static String describeCell(long worldSeed, int ccx, int ccz) {
        return describeCell(worldSeed, ccx, ccz, 0);
    }

    /**
     * The phase overload adds `prefab=[...]` (see describePrefab).
     * Prefabs depend on phase via roomRectOf; slots do not.
     * Uses the same phase for neighbors; the next overload takes an exact callback.
     */
    public static String describeCell(long worldSeed, int ccx, int ccz, int phase) {
        int ph = phase;
        return describeCell(worldSeed, ccx, ccz, phase, id -> ph);
    }

    /** Same, with a callback for neighboring phases so `=in` stays exact after bumps. */
    public static String describeCell(long worldSeed, int ccx, int ccz, int phase,
                                      java.util.function.Function<String, Integer> phaseForRoom) {
        StringBuilder sb = new StringBuilder();
        long[] parent = treeParent(ccx, ccz);
        sb.append("parent=").append(parent == null ? "-" : parent[0] + "," + parent[1]);
        String[] names = {"E", "S", "W", "N"};
        for (int d = 0; d < 4; d++) {
            sb.append(' ').append(names[d]).append('=');
            if (isInternalFootprintEdge(worldSeed, ccx, ccz, d, phase, phaseForRoom)) {
                sb.append("=in");
                continue;
            }
            int[] slots = edgeSlots(worldSeed, ccx, ccz, DIRS[d][0], DIRS[d][1]);
            if (slots.length == 0) {
                sb.append('x');
            } else {
                for (int i = 0; i < slots.length; i++) {
                    if (i > 0) {
                        sb.append('+');
                    }
                    sb.append(slots[i]);
                }
            }
        }
        sb.append(" prefab=[").append(describePrefab(worldSeed, ccx, ccz, phase)).append(']');
        return sb.toString();
    }

    private Level0Debug() {
    }
}

package com.example.backrooms.world.gen.level0;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.LevelPalettes;
import com.example.backrooms.world.gen.level0.Level0Partitions.PartitionLayout;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.setLocal;
import static com.example.backrooms.world.gen.level0.Level0CellMath.edgeSlots;
import static com.example.backrooms.world.gen.level0.Level0CellMath.roomRectOf;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Halls.ConnectorPlan;
import static com.example.backrooms.world.gen.level0.Level0Halls.planConnector;
import static com.example.backrooms.world.gen.level0.Level0Partitions.computePartitions;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isPrefabCell;
import static com.example.backrooms.world.gen.level0.Level0Seeds.*;

/**
 * Columns in wide Level 0 halls, planned in fixed two-by-two cell domains.
 */
public final class Level0Columns {
    public static final int DOMAIN_CELLS = 2;
    private static final int PLAN_V2 = 0xC02;
    private static final Comparator<HallBody> HALL_ORDER = Comparator
            .comparingInt((HallBody h) -> h.ax).thenComparingInt(h -> h.az)
            .thenComparingInt(h -> h.bx).thenComparingInt(h -> h.bz).thenComparingInt(h -> h.p)
            .thenComparingInt(h -> h.srcCx).thenComparingInt(h -> h.srcCz)
            .thenComparingInt(h -> h.srcDir).thenComparingInt(h -> h.srcP);

    public record Domain(int cellX, int cellZ) {
        public static Domain ofCell(int cellX, int cellZ) {
            return new Domain(Math.floorDiv(cellX, DOMAIN_CELLS) * DOMAIN_CELLS,
                    Math.floorDiv(cellZ, DOMAIN_CELLS) * DOMAIN_CELLS);
        }

        public Level0PrefabSlices.Rect bounds() {
            return new Level0PrefabSlices.Rect(cellX * CELL, cellZ * CELL,
                    (cellX + DOMAIN_CELLS) * CELL, (cellZ + DOMAIN_CELLS) * CELL);
        }
    }

    /**
     * Hall body for one slot, used in the union. place is the placement area
     * (body plus stretch, inclusive world coordinates). The mouth counts toward
     * trigger size but cannot hold columns. Narrow spine tails and doglegs keep
     * columns away from the neck. Canonical endpoints (ax,az,bx,bz) match
     * edgeSlots/hallLampMode, with phases in the same order.
     */
    public static final class HallBody {
        public final int srcCx, srcCz, srcDir, srcP;
        public final int ax, az, bx, bz, p, phaseA, phaseB;
        public final boolean alongAxis;
        public final int px0, px1, pz0, pz1; // place: body and stretch combined (inclusive).
        public final int[] mouth; // {x0,x1,z0,z1} or null.
        public final java.util.List<int[]> narrowTails; // Narrow spine tails outside place (inclusive).
        public final java.util.List<int[]> doglegs; // Dogleg branches (inclusive).
        public HallBody(int srcCx, int srcCz, int srcDir, int srcP,
                 int ax, int az, int bx, int bz, int p, int phaseA, int phaseB,
                 boolean alongAxis, int px0, int px1, int pz0, int pz1,
                 int[] mouth, java.util.List<int[]> narrowTails, java.util.List<int[]> doglegs) {
            this.srcCx = srcCx; this.srcCz = srcCz; this.srcDir = srcDir; this.srcP = srcP;
            this.ax = ax; this.az = az; this.bx = bx; this.bz = bz; this.p = p;
            this.phaseA = phaseA; this.phaseB = phaseB;
            this.alongAxis = alongAxis;
            this.px0 = px0; this.px1 = px1; this.pz0 = pz0; this.pz1 = pz1;
            this.mouth = mouth;
            this.narrowTails = narrowTails;
            this.doglegs = doglegs;
        }
    }

    /**
     * One column row: lateral position q, footprint side foot (1/2/3),
     * fixed face-to-face air gap, and footprint minimum corners [x,z].
     */
    public static final class ColumnRow {
        public final boolean alongX;
        public final int qLat;
        public final int foot;
        public final int gap;
        public final java.util.List<int[]> feet;
        public ColumnRow(boolean alongX, int qLat, int foot, int gap, java.util.List<int[]> feet) {
            this.alongX = alongX; this.qLat = qLat; this.foot = foot; this.gap = gap; this.feet = feet;
        }
    }

    /** Union component: members, bounding box, core, and rows (empty if skipped or none fit). */
    public static final class ColumnComponent {
        public final java.util.List<HallBody> members;
        public final int x0, x1, z0, z1; // Inclusive bounding box of place and mouth.
        public final int[] core; // Inclusive overlap core {cx0,cx1,cz0,cz1}, preferred for centering.
        public final java.util.List<ColumnRow> rows;
        public ColumnComponent(java.util.List<HallBody> members, int x0, int x1, int z0, int z1,
                        int[] core, java.util.List<ColumnRow> rows) {
            this.members = members; this.x0 = x0; this.x1 = x1; this.z0 = z0; this.z1 = z1;
            this.core = core;
            this.rows = rows;
        }
    }

    /**
     * Cache partitions and footprints of rooms intersecting the component box.
     * Build once per component: the lateral search calls canPlaceColumnFoot
     * hundreds of times, so rerunning computePartitions would stall chunk
     * generation workers and live recarve on the server thread.
     */
    public static final class ColumnScope {
        public final java.util.List<HallBody> members;
        /** Partitions of non-prefab rooms intersecting the box (roomId to layout). */
        public final java.util.Map<String, PartitionLayout> parts;
        /** Prefab footprints intersecting the box; leave unique rooms untouched. */
        public final java.util.List<int[]> prefabRects;
        public ColumnScope(java.util.List<HallBody> members,
                    java.util.Map<String, PartitionLayout> parts,
                    java.util.List<int[]> prefabRects) {
            this.members = members; this.parts = parts; this.prefabRects = prefabRects;
        }
    }

    /** Column footprint side 1/2/3, weighted 2:2:1. */
    public static int pickColumnFoot(RandomSource r) {
        int v = r.nextInt(5);
        if (v < 2) {
            return 1;
        }
        if (v < 4) {
            return 2;
        }
        return 3;
    }

    /** Fold each canonical edge and slot once; facing halves describe the same hall. */
    public static long columnCompSeed(long worldSeed, java.util.List<HallBody> sorted, int salt) {
        long h = mixSeed(worldSeed, salt, PLAN_V2, 7);
        HallBody prev = null;
        for (HallBody m : sorted) {
            if (prev != null && prev.ax == m.ax && prev.az == m.az
                    && prev.bx == m.bx && prev.bz == m.bz && prev.p == m.p) continue;
            h = mixSeed(h, m.ax, m.az, m.p);
            h = mixSeed(h, m.bx, m.bz, m.phaseA);
            h = mixSeed(h, m.phaseB, 0, PLAN_V2);
            prev = m;
        }
        return h;
    }

    public static List<ColumnComponent> planColumnDomain(long worldSeed, int cellX, int cellZ,
                                                         Function<String, Integer> phaseForRoom) {
        if (!cfg().columnsEnabled) return List.of();
        Domain domain = Domain.ofCell(cellX, cellZ);
        var bounds = domain.bounds();
        List<HallBody> bodies = collectHallBodies(worldSeed,
                domain.cellX - 1, domain.cellX + DOMAIN_CELLS,
                domain.cellZ - 1, domain.cellZ + DOMAIN_CELLS, phaseForRoom);
        List<HallBody> visible = new ArrayList<>();
        for (HallBody body : bodies) {
            // Generation only carves a source cell's connectors in this neighborhood.
            int clipX0 = Math.max(bounds.x0(), (body.srcCx - 1) * CELL);
            int clipZ0 = Math.max(bounds.z0(), (body.srcCz - 1) * CELL);
            int clipX1 = Math.min(bounds.x1() - 1, (body.srcCx + 2) * CELL - 1);
            int clipZ1 = Math.min(bounds.z1() - 1, (body.srcCz + 2) * CELL - 1);
            int px0 = Math.max(body.px0, clipX0), pz0 = Math.max(body.pz0, clipZ0);
            int px1 = Math.min(body.px1, clipX1), pz1 = Math.min(body.pz1, clipZ1);
            if (px0 > px1 || pz0 > pz1) continue;
            int[] mouth = body.mouth;
            if (mouth != null) {
                int mx0 = Math.max(mouth[0], clipX0), mx1 = Math.min(mouth[1], clipX1);
                int mz0 = Math.max(mouth[2], clipZ0), mz1 = Math.min(mouth[3], clipZ1);
                mouth = mx0 > mx1 || mz0 > mz1 ? null : new int[]{mx0, mx1, mz0, mz1};
            }
            visible.add(new HallBody(body.srcCx, body.srcCz, body.srcDir, body.srcP,
                    body.ax, body.az, body.bx, body.bz, body.p, body.phaseA, body.phaseB,
                    body.alongAxis, px0, px1, pz0, pz1, mouth, body.narrowTails, body.doglegs));
        }
        return buildColumnComponents(worldSeed, visible, phaseForRoom);
    }

    /**
     * Hall bodies for cells [ccx0..ccx1]x[ccz0..ccz1] from the shared ConnectorPlan.
     * Excludes merges and short or collapsed halls.
     */
    public static java.util.List<HallBody> collectHallBodies(long worldSeed,
                                                              int ccx0, int ccx1, int ccz0, int ccz1,
                                                              java.util.function.Function<String, Integer> phaseForRoom) {
        java.util.List<HallBody> out = new java.util.ArrayList<>();
        for (int ccx = ccx0; ccx <= ccx1; ccx++) {
            for (int ccz = ccz0; ccz <= ccz1; ccz++) {
                int baseX = ccx * CELL;
                int baseZ = ccz * CELL;
                int phase = phaseForRoom.apply(Level0Layout.roomId(ccx, ccz));
                int[] r = roomRectOf(worldSeed, ccx, ccz, phase);
                int rx0 = r[0], rz0 = r[1], rx1 = r[2], rz1 = r[3];
                for (int d = 0; d < 4; d++) {
                    if (Level0PrefabSlices.active(worldSeed) != null
                            && Level0Prefabs.isInternalFootprintEdge(worldSeed, ccx, ccz, d, phase, phaseForRoom)) {
                        continue;
                    }
                    int[] slots = edgeSlots(worldSeed, ccx, ccz, DIRS[d][0], DIRS[d][1]);
                    for (int p : slots) {
                        ConnectorPlan plan = planConnector(worldSeed, ccx, ccz, baseX, baseZ,
                                rx0, rz0, rx1, rz1, phase, d, p, phaseForRoom);
                        if (plan.merged || plan.shortNeck || plan.range == null || plan.span == null) {
                            continue;
                        }
                        boolean axis = plan.axis;
                        int[] span = plan.span;
                        int[] stretch = plan.stretch;
                        int a0 = Math.min(plan.range[0], plan.range[1]);
                        int a1 = Math.max(plan.range[0], plan.range[1]);
                        int px0, px1, pz0, pz1;
                        if (axis) {
                            px0 = a0; px1 = a1; pz0 = span[0]; pz1 = span[1];
                            if (stretch != null) {
                                px0 = Math.min(px0, stretch[0]);
                                px1 = Math.max(px1, stretch[1]);
                            }
                        } else {
                            px0 = span[0]; px1 = span[1]; pz0 = a0; pz1 = a1;
                            if (stretch != null) {
                                pz0 = Math.min(pz0, stretch[0]);
                                pz1 = Math.max(pz1, stretch[1]);
                            }
                        }
                        int[] mouthRect = null;
                        if (plan.mouth != null) {
                            if (axis) {
                                mouthRect = new int[]{plan.tip, plan.tip, plan.mouth[0], plan.mouth[1] - 1};
                            } else {
                                mouthRect = new int[]{plan.mouth[0], plan.mouth[1] - 1, plan.tip, plan.tip};
                            }
                        }
                        // Narrow spine tails outside place and dogleg branches require clearance.
                        java.util.List<int[]> tails = new java.util.ArrayList<>();
                        java.util.List<int[]> dogs = new java.util.ArrayList<>();
                        collectNeckExclusions(ccx, ccz, baseX, baseZ, rx0, rz0, rx1, rz1, d, p,
                                axis, px0, px1, pz0, pz1, tails, dogs);
                        out.add(new HallBody(ccx, ccz, d, p, plan.ax, plan.az, plan.bx, plan.bz, p,
                                plan.phaseA, plan.phaseB,
                                axis, px0, px1, pz0, pz1, mouthRect, tails, dogs));
                    }
                }
            }
        }
        return out;
    }

    /**
     * Narrow neck sections: spine ends outside place and dogleg branches.
     * Match buildConnector's full-length carveBar and dogleg conditions.
     * Rectangles [x0,x1,z0,z1] are inclusive.
     */
    public static void collectNeckExclusions(int ccx, int ccz, int baseX, int baseZ,
                                              int rx0, int rz0, int rx1, int rz1, int dir, int p,
                                              boolean axis, int px0, int px1, int pz0, int pz1,
                                              java.util.List<int[]> tails, java.util.List<int[]> dogs) {
        int aw = baseX + p;
        int az = baseZ + p;
        if (dir == 0) {
            int border = baseX + CELL;
            int sx0 = rx1 - 1, sx1 = border + 1, sz0 = az - 1, sz1 = az + 1;
            if (sx0 < px0) {
                tails.add(new int[]{sx0, Math.min(sx1, px0 - 1), sz0, sz1});
            }
            if (sx1 > px1) {
                tails.add(new int[]{Math.max(sx0, px1 + 1), sx1, sz0, sz1});
            }
            if (az + 1 < rz0) {
                dogs.add(new int[]{rx1 - 1, rx1 + 1, az - 1, rz0});
            } else if (az - 1 > rz1 - 1) {
                dogs.add(new int[]{rx1 - 1, rx1 + 1, rz1 - 1, az + 1});
            }
        } else if (dir == 1) {
            int border = baseZ + CELL;
            int sx0 = aw - 1, sx1 = aw + 1, sz0 = rz1 - 1, sz1 = border + 1;
            if (sz0 < pz0) {
                tails.add(new int[]{sx0, sx1, sz0, Math.min(sz1, pz0 - 1)});
            }
            if (sz1 > pz1) {
                tails.add(new int[]{sx0, sx1, Math.max(sz0, pz1 + 1), sz1});
            }
            if (aw + 1 < rx0) {
                dogs.add(new int[]{aw - 1, rx0, rz1 - 1, rz1 + 1});
            } else if (aw - 1 > rx1 - 1) {
                dogs.add(new int[]{rx1 - 1, aw + 1, rz1 - 1, rz1 + 1});
            }
        } else if (dir == 2) {
            int border = baseX;
            int sx0 = border - 1, sx1 = rx0 + 1, sz0 = az - 1, sz1 = az + 1;
            if (sx0 < px0) {
                tails.add(new int[]{sx0, Math.min(sx1, px0 - 1), sz0, sz1});
            }
            if (sx1 > px1) {
                tails.add(new int[]{Math.max(sx0, px1 + 1), sx1, sz0, sz1});
            }
            if (az + 1 < rz0) {
                dogs.add(new int[]{rx0 - 1, rx0 + 1, az - 1, rz0});
            } else if (az - 1 > rz1 - 1) {
                dogs.add(new int[]{rx0 - 1, rx0 + 1, rz1 - 1, az + 1});
            }
        } else {
            int border = baseZ;
            int sx0 = aw - 1, sx1 = aw + 1, sz0 = border - 1, sz1 = rz0 + 1;
            if (sz0 < pz0) {
                tails.add(new int[]{sx0, sx1, sz0, Math.min(sz1, pz0 - 1)});
            }
            if (sz1 > pz1) {
                tails.add(new int[]{sx0, sx1, Math.max(sz0, pz1 + 1), sz1});
            }
            if (aw + 1 < rx0) {
                dogs.add(new int[]{aw - 1, rx0, rz0 - 1, rz0 + 1});
            } else if (aw - 1 > rx1 - 1) {
                dogs.add(new int[]{rx1 - 1, aw + 1, rz0 - 1, rz0 + 1});
            }
        }
        tails.removeIf(t -> t[0] > t[1] || t[2] > t[3]);
    }

    /** Edge contact or overlap; corner contact does not join components. */
    public static boolean rectsTouchOrOverlap(int ax0, int ax1, int az0, int az1,
                                               int bx0, int bx1, int bz0, int bz1) {
        boolean overlap = ax0 <= bx1 && bx0 <= ax1 && az0 <= bz1 && bz0 <= az1;
        if (overlap) {
            return true;
        }
        boolean xAdj = (ax1 + 1 == bx0 || bx1 + 1 == ax0) && az0 <= bz1 && bz0 <= az1;
        boolean zAdj = (az1 + 1 == bz0 || bz1 + 1 == az0) && ax0 <= bx1 && bx0 <= ax1;
        return xAdj || zAdj;
    }

    /**
     * Build union components from hall bodies and plan column rows.
     * Eligible if max(w,d) &gt; 20, or if several distinct halls span &gt; colCrossMin.
     * Chance is cfg().colTriggerP; membership is limited to the supplied bodies.
     */
    public static java.util.List<ColumnComponent> buildColumnComponents(long worldSeed,
                                                                 java.util.List<HallBody> bodies,
                                                                 java.util.function.Function<String, Integer> phaseForRoom) {
        java.util.List<ColumnComponent> out = new java.util.ArrayList<>();
        int n = bodies.size();
        if (n == 0) {
            return out;
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        java.util.function.IntUnaryOperator find = new java.util.function.IntUnaryOperator() {
            @Override
            public int applyAsInt(int x) {
                while (parent[x] != x) {
                    parent[x] = parent[parent[x]];
                    x = parent[x];
                }
                return x;
            }
        };
        for (int i = 0; i < n; i++) {
            HallBody a = bodies.get(i);
            for (int j = i + 1; j < n; j++) {
                HallBody b = bodies.get(j);
                if (rectsTouchOrOverlap(a.px0, a.px1, a.pz0, a.pz1, b.px0, b.px1, b.pz0, b.pz1)) {
                    int ra = find.applyAsInt(i), rb = find.applyAsInt(j);
                    if (ra != rb) {
                        parent[ra] = rb;
                    }
                }
            }
        }
        java.util.Map<Integer, java.util.List<HallBody>> groups = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) {
            int r = find.applyAsInt(i);
            groups.computeIfAbsent(r, k -> new java.util.ArrayList<>()).add(bodies.get(i));
        }
        for (java.util.List<HallBody> g : groups.values()) {
            g.sort(HALL_ORDER);
            int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE;
            int z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;
            for (HallBody m : g) {
                x0 = Math.min(x0, m.px0); x1 = Math.max(x1, m.px1);
                z0 = Math.min(z0, m.pz0); z1 = Math.max(z1, m.pz1);
                if (m.mouth != null) {
                    x0 = Math.min(x0, m.mouth[0]); x1 = Math.max(x1, m.mouth[1]);
                    z0 = Math.min(z0, m.mouth[2]); z1 = Math.max(z1, m.mouth[3]);
                }
            }
            int w = x1 - x0 + 1, d = z1 - z0 + 1;
            int distinct = distinctHallKeys(g).size();
            boolean big = Math.max(w, d) > 20;
            boolean cross = distinct >= 2 && Math.max(w, d) > cfg().colCrossMin;
            if (!big && !cross) {
                continue;
            }
            long seedT = columnCompSeed(worldSeed, g, COLUMN_TRIGGER_SALT);
            if (RandomSource.create(seedT).nextFloat() >= cfg().colTriggerP) {
                continue;
            }
            int[] core = columnCore(g, x0, x1, z0, z1);
            ColumnScope scope = buildColumnScope(worldSeed, g, x0, x1, z0, z1, phaseForRoom);
            java.util.List<ColumnRow> rows = computeColumnRows(worldSeed, scope, x0, x1, z0, z1, core);
            if (!rows.isEmpty()) {
                out.add(new ColumnComponent(g, x0, x1, z0, z1, core, rows));
            }
        }
        out.sort(Comparator.comparing(c -> c.members.get(0), HALL_ORDER));
        return out;
    }

    /** Distinct component halls, keyed by canonical edge and slot; both sides count as one. */
    public static java.util.Set<String> distinctHallKeys(java.util.List<HallBody> members) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (HallBody m : members) {
            out.add(m.ax + "," + m.az + "," + m.bx + "," + m.bz + "#" + m.p);
        }
        return out;
    }

    /**
     * Overlap core: place cells covered by at least two hall bodies. Prefer rows
     * through the core to break up the open center. If bodies touch without
     * overlapping, use the middle 3x3 of the bounding box instead.
     */
    public static int[] columnCore(java.util.List<HallBody> members, int x0, int x1, int z0, int z1) {
        int cx0 = Integer.MAX_VALUE, cx1 = Integer.MIN_VALUE;
        int cz0 = Integer.MAX_VALUE, cz1 = Integer.MIN_VALUE;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int cover = 0;
                for (HallBody m : members) {
                    if (x >= m.px0 && x <= m.px1 && z >= m.pz0 && z <= m.pz1) {
                        cover++;
                        if (cover >= 2) {
                            break;
                        }
                    }
                }
                if (cover >= 2) {
                    cx0 = Math.min(cx0, x); cx1 = Math.max(cx1, x);
                    cz0 = Math.min(cz0, z); cz1 = Math.max(cz1, z);
                }
            }
        }
        if (cx0 == Integer.MAX_VALUE) {
            int mx = (x0 + x1) / 2, mz = (z0 + z1) / 2;
            cx0 = Math.max(x0, mx - 1); cx1 = Math.min(x1, mx + 1);
            cz0 = Math.max(z0, mz - 1); cz1 = Math.min(z1, mz + 1);
        }
        return new int[]{cx0, cx1, cz0, cz1};
    }

    /**
     * Cache room partitions and prefab footprints that intersect the component box.
     * Spawn enters parts as a regular room, so its partitions count, but not
     * prefabRects (isPrefabCell is false). A hall extending into spawn (+over)
     * remains eligible for columns.
     */
    public static ColumnScope buildColumnScope(long worldSeed, java.util.List<HallBody> members,
                                                int x0, int x1, int z0, int z1,
                                                java.util.function.Function<String, Integer> phaseForRoom) {
        java.util.Map<String, PartitionLayout> parts = new java.util.HashMap<>();
        java.util.List<int[]> prefabRects = new java.util.ArrayList<>();
        int ocx0 = Math.floorDiv(x0 - 1, CELL), ocx1 = Math.floorDiv(x1 + 1, CELL);
        int ocz0 = Math.floorDiv(z0 - 1, CELL), ocz1 = Math.floorDiv(z1 + 1, CELL);
        for (int ox = ocx0; ox <= ocx1; ox++) {
            for (int oz = ocz0; oz <= ocz1; oz++) {
                String id = Level0Layout.roomId(ox, oz);
                int ph = phaseForRoom.apply(id);
                int[] rr = roomRectOf(worldSeed, ox, oz, ph);
                // Add one in every direction: a neighboring partition just outside
                // the box can still block a footprint (Chebyshev distance ≤1).
                if (rr[2] - 1 < x0 - 1 || rr[0] > x1 + 1 || rr[3] - 1 < z0 - 1 || rr[1] > z1 + 1) {
                    continue;
                }
                if (isPrefabCell(worldSeed, ox, oz, ph)) {
                    if (Level0PrefabSlices.active(worldSeed) == null) prefabRects.add(rr);
                    continue;
                }
                PartitionLayout pl = computePartitions(worldSeed, ox, oz, ph, rr[0], rr[1], rr[2], rr[3]);
                if (pl != null) {
                    parts.put(id, pl);
                }
            }
        }
        Level0PrefabSlices slices = Level0PrefabSlices.active(worldSeed);
        if (slices != null) {
            for (var slice : slices.intersecting(new Level0PrefabSlices.Rect(x0, z0, x1 + 1, z1 + 1))) {
                prefabRects.add(slice.footprint().bounds());
            }
        }
        return new ColumnScope(members, parts, prefabRects);
    }

    /**
     * Component rows. Choose orientation 50/50 unless the short side is ≤5,
     * then follow the long side. Sample eligible lateral positions uniformly,
     * favoring the overlap core to fill the open middle rather than the edges.
     * Shift the start along the axis toward the core in either orientation.
     */
    public static java.util.List<ColumnRow> computeColumnRows(long worldSeed,
                                                               ColumnScope scope,
                                                               int x0, int x1, int z0, int z1,
                                                               int[] core) {
        java.util.List<HallBody> members = scope.members;
        java.util.List<ColumnRow> rows = new java.util.ArrayList<>();
        long seedO = columnCompSeed(worldSeed, members, COLUMN_ORIENT_SALT);
        boolean alongX = RandomSource.create(seedO).nextFloat() < 0.5f;
        int w = x1 - x0 + 1, d = z1 - z0 + 1;
        if (w <= 5 && d > 5) {
            alongX = false;
        } else if (d <= 5 && w > 5) {
            alongX = true;
        }
        long seedF = columnCompSeed(worldSeed, members, COLUMN_FOOT_SALT);
        RandomSource rFoot0 = RandomSource.create(seedF);
        int foot0 = pickColumnFoot(rFoot0); // 1/2/3 weighted 2:2:1.
        // Eligible lateral positions, favoring the core.
        long seedB = columnCompSeed(worldSeed, members, COLUMN_BAND_SALT);
        RandomSource rBand = RandomSource.create(seedB);
        java.util.List<Integer> band = preferCoreBand(
                feasibleLateral(worldSeed, scope, x0, x1, z0, z1, alongX, foot0),
                alongX, foot0, core);
        if (band.isEmpty()) {
            return rows;
        }
        int q = band.get(rBand.nextInt(band.size()));
        int startOff = rBand.nextInt(5);
        long seedW0 = columnCompSeed(worldSeed, members, COLUMN_WALK_SALT);
        long seedJ0 = columnCompSeed(worldSeed, members, COLUMN_JITTER_SALT);
        RandomSource rWalk0 = RandomSource.create(seedW0);
        int gap0 = 1 + rWalk0.nextInt(4); // One gap for the entire row.
        ColumnRow r0 = walkSingleRow(worldSeed, scope, x0, x1, z0, z1, alongX, q, foot0,
                biasedStart(x0, x1, z0, z1, alongX, foot0, startOff, core), gap0,
                rWalk0, RandomSource.create(seedJ0));
        if (r0.feet.size() < 2) {
            return rows;
        }
        rows.add(r0);
        // Second and third rows (up to three total). A row with the same footprint
        // size uses the previous start and gap so its columns line up. A different
        // footprint size gets an independent walk.
        long seedN = columnCompSeed(worldSeed, members, COLUMN_NEXT_SALT);
        long seedS = columnCompSeed(worldSeed, members, COLUMN_SAME_SALT);
        RandomSource rNext = RandomSource.create(seedN);
        RandomSource rSame = RandomSource.create(seedS);
        int prevQ = q, prevFoot = foot0, prevStartOff = startOff, prevGap = gap0;
        for (int ri = 1; ri < 3; ri++) {
            if (rNext.nextFloat() >= cfg().colNextRowP) {
                break;
            }
            int gap = 2 + rNext.nextInt(4); // 2..5 between faces.
            int foot = prevFoot;
            if (rSame.nextFloat() >= cfg().colSameFootP) {
                foot = pickColumnFoot(rSame);
            }
            // Choose the side where the row fits; roll if both fit.
            // Face-to-face gap: qPos = prevQ+prevFoot+gap; qNeg+foot+gap = prevQ.
            int qPos = prevQ + prevFoot + gap;
            int qNeg = prevQ - gap - foot;
            int chosen = Integer.MIN_VALUE;
            boolean posOk = freeRowBand(rows, qPos, foot)
                    && lateralHasTwo(worldSeed, scope, x0, x1, z0, z1, alongX, foot, qPos);
            boolean negOk = freeRowBand(rows, qNeg, foot)
                    && lateralHasTwo(worldSeed, scope, x0, x1, z0, z1, alongX, foot, qNeg);
            if (posOk && negOk) {
                chosen = rNext.nextBoolean() ? qPos : qNeg;
            } else if (posOk) {
                chosen = qPos;
            } else if (negOk) {
                chosen = qNeg;
            } else {
                break; // No room now or for later rows.
            }
            // Start offset and walk for the new row use separate streams to avoid shifting others.
            long sW = columnCompSeed(worldSeed, members, COLUMN_WALK_SALT + ri * 100);
            long sJ = columnCompSeed(worldSeed, members, COLUMN_JITTER_SALT + ri * 100);
            RandomSource rw = RandomSource.create(sW);
            RandomSource rj = RandomSource.create(sJ);
            int stOff;
            int gapFixed;
            if (foot == prevFoot) {
                stOff = prevStartOff;
                gapFixed = prevGap;
            } else {
                stOff = rw.nextInt(5);
                gapFixed = 1 + rw.nextInt(4);
            }
            ColumnRow rn = walkSingleRow(worldSeed, scope, x0, x1, z0, z1, alongX, chosen, foot,
                    biasedStart(x0, x1, z0, z1, alongX, foot, stOff, core), gapFixed, rw, rj);
            rn.feet.removeIf(f -> overlapsEarlierFoot(rows, f, rn.foot));
            if (rn.feet.size() < 2) {
                break;
            }
            rows.add(rn);
            prevQ = chosen;
            prevFoot = foot;
            prevStartOff = stOff;
            prevGap = gapFixed;
        }
        return rows;
    }

    private static boolean freeRowBand(List<ColumnRow> rows, int q, int foot) {
        for (ColumnRow row : rows) {
            if (q < row.qLat + row.foot && row.qLat < q + foot) return false;
        }
        return true;
    }

    private static boolean overlapsEarlierFoot(List<ColumnRow> rows, int[] f, int foot) {
        for (ColumnRow row : rows) {
            for (int[] other : row.feet) {
                if (f[0] < other[0] + row.foot && other[0] < f[0] + foot
                        && f[1] < other[1] + row.foot && other[1] < f[1] + foot) return true;
            }
        }
        return false;
    }

    /**
     * Prefer eligible lateral positions whose strips cross the core; the row
     * extends along the axis to reach it. If none qualify, keep all eligible positions.
     */
    public static java.util.List<Integer> preferCoreBand(java.util.List<Integer> band,
                                                          boolean alongX, int foot, int[] core) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        int c0 = alongX ? core[2] : core[0];
        int c1 = alongX ? core[3] : core[1];
        for (int q : band) {
            if (q <= c1 && q + foot - 1 >= c0) {
                out.add(q);
            }
        }
        return out.isEmpty() ? band : out;
    }

    /**
     * Bias the start toward the core: min(bboxMin+off, coreMin-foot), clamped
     * to the bounding box. The row starts before the core and runs through it
     * unless a stop roll ends it sooner. Deterministic.
     * Returns an offset from bboxMin; walkSingleRow adds the base.
     */
    public static int biasedStart(int x0, int x1, int z0, int z1,
                                   boolean alongX, int foot, int startOff, int[] core) {
        int sMin = alongX ? x0 : z0;
        int sMax = alongX ? x1 : z1;
        int coreMin = alongX ? core[0] : core[2];
        int coreMax = alongX ? core[1] : core[3];
        int s = Math.min(sMin + startOff, coreMin - foot);
        s = Math.max(s, sMin);
        s = Math.min(s, coreMax);
        if (s + foot - 1 > sMax) {
            s = sMax - foot + 1;
        }
        // If the box is shorter than foot, the walk is empty and the row is discarded.
        return Math.max(s, sMin) - sMin;
    }

    public static boolean lateralFits(int x0, int x1, int z0, int z1, boolean alongX, int foot, int q) {
        if (alongX) {
            return q >= z0 && q + foot - 1 <= z1;
        }
        return q >= x0 && q + foot - 1 <= x1;
    }

    /** Eligible lateral positions have at least two valid footprints along the axis (coarse geometry). */
    public static java.util.List<Integer> feasibleLateral(long worldSeed, ColumnScope scope,
                                                           int x0, int x1, int z0, int z1,
                                                           boolean alongX, int foot) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        if (alongX) {
            for (int q = z0; q + foot - 1 <= z1; q++) {
                int cnt = 0;
                for (int x = x0; x + foot - 1 <= x1; x++) {
                    if (canPlaceColumnFoot(worldSeed, scope, x, q, foot)) {
                        cnt++;
                        if (cnt >= 2) {
                            break;
                        }
                    }
                }
                if (cnt >= 2) {
                    out.add(q);
                }
            }
        } else {
            for (int q = x0; q + foot - 1 <= x1; q++) {
                int cnt = 0;
                for (int z = z0; z + foot - 1 <= z1; z++) {
                    if (canPlaceColumnFoot(worldSeed, scope, q, z, foot)) {
                        cnt++;
                        if (cnt >= 2) {
                            break;
                        }
                    }
                }
                if (cnt >= 2) {
                    out.add(q);
                }
            }
        }
        return out;
    }

    public static boolean lateralHasTwo(long worldSeed, ColumnScope scope,
                                         int x0, int x1, int z0, int z1,
                                         boolean alongX, int foot, int q) {
        if (!lateralFits(x0, x1, z0, z1, alongX, foot, q)) {
            return false;
        }
        int cnt = 0;
        if (alongX) {
            for (int x = x0; x + foot - 1 <= x1; x++) {
                if (canPlaceColumnFoot(worldSeed, scope, x, q, foot)) {
                    cnt++;
                    if (cnt >= 2) {
                        return true;
                    }
                }
            }
        } else {
            for (int z = z0; z + foot - 1 <= z1; z++) {
                if (canPlaceColumnFoot(worldSeed, scope, q, z, foot)) {
                    cnt++;
                    if (cnt >= 2) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Walk one row from bboxMin+startOff in fixed steps of foot+gapFixed.
     * After two columns, roll cfg().colStopP before each additional column.
     * Jitter by ±1 with chance cfg().colJitterP if it fits. Measure jitter from
     * the baseline qLat, without affecting axial spacing or later columns.
     * RNG consumption order matches in all chunks; rWalk is only for stop rolls.
     */
    public static ColumnRow walkSingleRow(long worldSeed, ColumnScope scope,
                                           int x0, int x1, int z0, int z1,
                                           boolean alongX, int qLat, int foot, int startOff, int gapFixed,
                                           RandomSource rWalk, RandomSource rJit) {
        java.util.List<int[]> feet = new java.util.ArrayList<>();
        if (alongX) {
            int x = x0 + startOff;
            while (x + foot - 1 <= x1) {
                if (feet.size() >= 2 && rWalk.nextFloat() < cfg().colStopP) {
                    break;
                }
                int qUse = qLat;
                if (!feet.isEmpty() && rJit.nextFloat() < cfg().colJitterP) {
                    int dq = rJit.nextBoolean() ? 1 : -1;
                    int qTry = qLat + dq;
                    if (qTry >= z0 && qTry + foot - 1 <= z1
                            && canPlaceColumnFoot(worldSeed, scope, x, qTry, foot)) {
                        qUse = qTry;
                    }
                }
                if (canPlaceColumnFoot(worldSeed, scope, x, qUse, foot)) {
                    feet.add(new int[]{x, qUse});
                }
                x += foot + gapFixed;
            }
        } else {
            int z = z0 + startOff;
            while (z + foot - 1 <= z1) {
                if (feet.size() >= 2 && rWalk.nextFloat() < cfg().colStopP) {
                    break;
                }
                int qUse = qLat;
                if (!feet.isEmpty() && rJit.nextFloat() < cfg().colJitterP) {
                    int dq = rJit.nextBoolean() ? 1 : -1;
                    int qTry = qLat + dq;
                    if (qTry >= x0 && qTry + foot - 1 <= x1
                            && canPlaceColumnFoot(worldSeed, scope, qTry, z, foot)) {
                        qUse = qTry;
                    }
                }
                if (canPlaceColumnFoot(worldSeed, scope, qUse, z, foot)) {
                    feet.add(new int[]{qUse, z});
                }
                z += foot + gapFixed;
            }
        }
        return new ColumnRow(alongX, qLat, foot, gapFixed, feet);
    }

    /**
     * Can a foot×foot footprint start at (fx,fz)? All cells must be inside place,
     * outside mouths and prefabs, and more than one block away by Chebyshev
     * distance from partitions, narrow tails, and doglegs. Outer room and hall
     * walls can touch the column. Geometry only; no world reads.
     */
    public static boolean canPlaceColumnFoot(long worldSeed, ColumnScope scope,
                                              int fx, int fz, int foot) {
        java.util.List<HallBody> members = scope.members;
        // 1. Every cell must fall inside place for at least one hall body.
        for (int dx = 0; dx < foot; dx++) {
            for (int dz = 0; dz < foot; dz++) {
                int x = fx + dx, z = fz + dz;
                boolean inside = false;
                for (HallBody m : members) {
                    if (x >= m.px0 && x <= m.px1 && z >= m.pz0 && z <= m.pz1) {
                        inside = true;
                        break;
                    }
                }
                if (!inside) {
                    return false;
                }
            }
        }
        // 2. Do not intersect mouths or prefab footprints.
        for (int dx = 0; dx < foot; dx++) {
            for (int dz = 0; dz < foot; dz++) {
                int x = fx + dx, z = fz + dz;
                for (HallBody m : members) {
                    if (m.mouth != null && x >= m.mouth[0] && x <= m.mouth[1] && z >= m.mouth[2] && z <= m.mouth[3]) {
                        return false;
                    }
                }
            }
        }
        for (int[] pr : scope.prefabRects) {
            if (fx + foot - 1 >= pr[0] && fx <= pr[2] - 1 && fz + foot - 1 >= pr[1] && fz <= pr[3] - 1) {
                return false;
            }
        }
        // 3. Stay more than one block from narrow tails and doglegs (Chebyshev distance).
        // Overlap is forbidden too: an entry dogleg can reach into place.
        for (int dx = -1; dx <= foot; dx++) {
            for (int dz = -1; dz <= foot; dz++) {
                int x = fx + dx, z = fz + dz;
                for (HallBody m : members) {
                    for (int[] t : m.narrowTails) {
                        if (x >= t[0] && x <= t[1] && z >= t[2] && z <= t[3]) {
                            return false;
                        }
                    }
                    for (int[] dg : m.doglegs) {
                        if (x >= dg[0] && x <= dg[1] && z >= dg[2] && z <= dg[3]) {
                            return false;
                        }
                    }
                }
            }
        }
        // 4. Use the scope cache to keep clear of partitions, excluding passages.
        // Solid wall sections block footprints within Chebyshev distance ≤1.
        for (PartitionLayout pl : scope.parts.values()) {
            if (columnTouchesPartition(pl, fx, fz, foot)) {
                return false;
            }
        }
        return true;
    }

    /** Is the footprint within Chebyshev distance ≤1 of a partition wall, excluding passages? */
    public static boolean columnTouchesPartition(PartitionLayout pl, int fx, int fz, int foot) {
        int ex0 = fx - 1, ex1 = fx + foot, ez0 = fz - 1, ez1 = fz + foot;
        for (int xp : pl.nsX) {
            if (xp < ex0 || xp > ex1) {
                continue;
            }
            // Passages in this wall.
            java.util.List<int[]> segs = new java.util.ArrayList<>();
            for (int[] p : pl.passes) {
                if (p[0] == 1 && p[1] == xp) {
                    segs.add(p);
                }
            }
            for (int z = pl.rz0; z <= pl.rz1 - 1; z++) {
                if (z < ez0 || z > ez1) {
                    continue;
                }
                boolean pass = false;
                for (int[] s : segs) {
                    if (z >= s[2] && z <= s[3]) {
                        pass = true;
                        break;
                    }
                }
                if (!pass) {
                    return true;
                }
            }
        }
        for (int zp : pl.ewZ) {
            if (zp < ez0 || zp > ez1) {
                continue;
            }
            java.util.List<int[]> segs = new java.util.ArrayList<>();
            for (int[] p : pl.passes) {
                if (p[0] == 0 && p[1] == zp) {
                    segs.add(p);
                }
            }
            for (int x = pl.rx0; x <= pl.rx1 - 1; x++) {
                if (x < ex0 || x > ex1) {
                    continue;
                }
                boolean pass = false;
                for (int[] s : segs) {
                    if (x >= s[2] && x <= s[3]) {
                        pass = true;
                        break;
                    }
                }
                if (!pass) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Place the part of the domain plan belonging to this chunk. */
    public static void applyColumnComponents(ChunkAccess chunk, int minX, int minZ,
                                              long worldSeed, String style,
                                              Function<String, Integer> phaseForRoom) {
        applyColumnComponents(chunk, minX, minZ, worldSeed, style, planColumnDomain(worldSeed,
                Math.floorDiv(minX, CELL), Math.floorDiv(minZ, CELL), phaseForRoom));
    }

    public static void applyColumnComponents(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                              String style, List<ColumnComponent> comps) {
        if (comps.isEmpty()) {
            return;
        }
        BlockState wall = LevelPalettes.get(style).wall();
        BlockState decor = LevelPalettes.swapForStyle(style, Blocks.YELLOW_WALLPAPER_DECORATIVE.get()
                .defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        placeColumnSlice(chunk, minX, minZ, worldSeed, comps, wall, decor);
    }

    static void placeColumnSlice(ChunkAccess chunk, int minX, int minZ, long worldSeed,
                                  List<ColumnComponent> comps, BlockState wall, BlockState decor) {
        Rect bounds = new Rect(minX, minZ, minX + 16, minZ + 16);
        for (ColumnPaint paint : columnPaint(worldSeed, comps, bounds)) {
            Rect clipped = paint.rect();
            for (int wx = clipped.x0(); wx < clipped.x1(); wx++) {
                for (int wz = clipped.z0(); wz < clipped.z1(); wz++) {
                    setLocal(chunk, minX, minZ, wx, wz, WALL_MIN_Y, paint.trim() ? decor : wall);
                    for (int y = WALL_MIN_Y + 1; y <= WALL_MAX_Y; y++) {
                        setLocal(chunk, minX, minZ, wx, wz, y, wall);
                    }
                }
            }
        }
    }

    public record ColumnPaint(Rect rect, boolean trim) {
    }

    public static List<ColumnPaint> columnPaint(long worldSeed, List<ColumnComponent> comps, Rect bounds) {
        List<ColumnPaint> paints = new ArrayList<>();
        for (ColumnComponent c : comps) {
            if (!intersects(c, bounds)) continue;
            RandomSource rDec = RandomSource.create(columnCompSeed(worldSeed, c.members, COLUMN_DECOR_SALT));
            forEachFootprint(c, foot -> {
                // Roll before clipping so every slice gets the same trim.
                boolean useDecor = rDec.nextFloat() < cfg().colDecorP;
                if (foot.intersects(bounds)) paints.add(new ColumnPaint(foot.intersection(bounds), useDecor));
            });
        }
        return paints;
    }

    static boolean intersects(ColumnComponent c, Rect bounds) {
        return c.x0 < bounds.x1() && c.x1 >= bounds.x0() && c.z0 < bounds.z1() && c.z1 >= bounds.z0();
    }

    static void forEachFootprint(ColumnComponent component, Consumer<Rect> visit) {
        for (ColumnRow row : component.rows) {
            List<int[]> sorted = new ArrayList<>(row.feet);
            sorted.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
            for (int[] f : sorted) {
                visit.accept(new Rect(f[0], f[1], f[0] + row.foot, f[1] + row.foot));
            }
        }
    }

    /** Slot column suffix in describeGeom: empty or +colNr[footGap..], from precomputed components. */
    public static String columnSuffixForSlot(java.util.List<ColumnComponent> comps,
                                      int ccx, int ccz, int dir, int p) {
        if (!cfg().columnsEnabled || comps.isEmpty()) {
            return "";
        }
        for (ColumnComponent c : comps) {
            boolean mine = false;
            for (HallBody m : c.members) {
                if (m.srcCx == ccx && m.srcCz == ccz && m.srcDir == dir && m.srcP == p) {
                    mine = true;
                    break;
                }
            }
            if (!mine) {
                continue;
            }
            StringBuilder sb = new StringBuilder("+col");
            sb.append(c.rows.size()).append('r');
            sb.append('[');
            for (int i = 0; i < c.rows.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                // Footprint g gap: 2g3 means 2x2 columns with 3 air blocks between them.
                sb.append(c.rows.get(i).foot).append('g').append(c.rows.get(i).gap);
            }
            sb.append(']');
            return sb.toString();
        }
        return "";
    }

    private Level0Columns() {
    }
}

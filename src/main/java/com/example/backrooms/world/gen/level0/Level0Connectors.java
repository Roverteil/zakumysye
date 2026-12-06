package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.level0.Level0Log;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static com.example.backrooms.world.gen.level0.Level0CellMath.*;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Halls.*;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isInternalFootprintEdge;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.isPrefabCell;

public final class Level0Connectors {
    public record Opening(Rect bounds, boolean replaceFloor) {
    }

    public record Doorway(int face, int openA, int openB, int spanStart, int spanEnd, boolean alongX) {
        public Rect wallBounds() {
            return alongX ? new Rect(spanStart, face, spanEnd + 1, face + 1)
                    : new Rect(face, spanStart, face + 1, spanEnd + 1);
        }
    }

    public record Connector(Owner source, int dir, int slot, int phase, List<Opening> openings, Doorway doorway) {
        public Rect writeWindow() {
            return Rect.cell(source).expanded(CELL);
        }
    }

    public static List<Connector> planCell(long seed, Owner source, int phase, int[] room, boolean warnOnFallback,
                                           Function<String, Integer> phases) {
        int x = source.x(), z = source.z();
        List<Connector> result = new ArrayList<>();
        boolean suppressed = false;
        for (int dir = 0; dir < 4; dir++) {
            if (isInternalFootprintEdge(seed, x, z, dir, phase, phases)) {
                suppressed = true;
                continue;
            }
            for (int p : edgeSlots(seed, x, z, DIRS[dir][0], DIRS[dir][1])) {
                result.add(planSlot(seed, source, phase, room, dir, p, phases));
            }
        }
        if (result.isEmpty() && !suppressed) {
            if (warnOnFallback) Level0Log.warn("cell {},{} has no doors, forcing east", x, z);
            result.add(planSlot(seed, source, phase, room, 0, CELL / 2, phases));
        }
        return result;
    }

    private static Connector planSlot(long seed, Owner source, int phase, int[] room, int dir, int slot,
                                      Function<String, Integer> phases) {
        int x = source.x(), z = source.z();
        int baseX = x * CELL, baseZ = z * CELL;
        int rx0 = room[0], rz0 = room[1], rx1 = room[2], rz1 = room[3];
        List<Opening> openings = new ArrayList<>();
        boolean alongX = dir == 0 || dir == 2;
        boolean forward = dir == 0 || dir == 1;
        int a = (alongX ? baseZ : baseX) + slot;
        int[] merge = mergeInfo(seed, x, z, baseX, baseZ, rx0, rz0, rx1, rz1, dir, slot, phases);
        if (merge != null) {
            int plane = merge[0];
            add(openings, alongX, plane - 1, plane - 1, merge[1], merge[2] - 1, false);
            add(openings, alongX, plane, plane, a - 1, a + 1, false);
            return new Connector(source, dir, slot, phase, openings, null);
        }

        int near = alongX ? (forward ? rx1 - 1 : rx0) : (forward ? rz1 - 1 : rz0);
        int face = near + (forward ? 1 : -1);
        int base = alongX ? baseX : baseZ;
        int edge = forward ? base + CELL + 1 : base - 1;
        int crossStart = alongX ? rz0 : rx0;
        int crossEnd = (alongX ? rz1 : rx1) - 1;
        int wallStart = alongX ? rx0 : rz0;
        int wallEnd = (alongX ? rx1 : rz1) - 1;
        int neckStart = forward ? near : near + 1;
        add(openings, alongX, neckStart, edge, a - 1, a + 1, true);

        Doorway doorway;
        int doglegStart = forward ? near : near - 1;
        if (a + 1 < crossStart) {
            add(openings, alongX, doglegStart, doglegStart + 2, a - 1, crossStart, true);
            doorway = new Doorway(crossStart - 1, doglegStart, doglegStart + 2, wallStart, wallEnd, alongX);
        } else if (a - 1 > crossEnd) {
            add(openings, alongX, doglegStart, doglegStart + 2, crossEnd, a + 1, true);
            doorway = new Doorway(crossEnd + 1, doglegStart, doglegStart + 2, wallStart, wallEnd, alongX);
        } else {
            doorway = new Doorway(face, a - 1, a + 1, crossStart, crossEnd, !alongX);
        }

        ConnectorPlan plan = planConnector(seed, x, z, baseX, baseZ, rx0, rz0, rx1, rz1, phase, dir, slot, phases);
        if (plan.span != null) {
            add(openings, alongX, plan.range[0], plan.range[1], plan.span[0], plan.span[1], true);
            if (plan.mouth != null) {
                add(openings, alongX, plan.tip, plan.tip, plan.mouth[0], plan.mouth[1] - 1, false);
            }
            if (plan.stretch != null) {
                add(openings, alongX, plan.stretch[0], plan.stretch[1], plan.span[0], plan.span[1], true);
            }
        }
        if (!cfg().partitionsEnabled || (cfg().prefabFootprintAnchor && isPrefabCell(seed, x, z, phase))) {
            doorway = null;
        }
        return new Connector(source, dir, slot, phase, openings, doorway);
    }

    private static void add(List<Opening> openings, boolean alongX, int a0, int a1, int b0, int b1, boolean floor) {
        int aLo = Math.min(a0, a1), aHi = Math.max(a0, a1) + 1;
        int bLo = Math.min(b0, b1), bHi = Math.max(b0, b1) + 1;
        openings.add(new Opening(alongX ? new Rect(aLo, bLo, aHi, bHi) : new Rect(bLo, aLo, bHi, aHi), floor));
    }

    private Level0Connectors() {
    }
}

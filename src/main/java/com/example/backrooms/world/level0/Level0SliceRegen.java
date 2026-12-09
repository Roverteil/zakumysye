package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0PrefabSliceStamp;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.example.backrooms.world.gen.level0.Level0Constants.BOTTOM_CAP_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.CAP_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.CELL;
import static com.example.backrooms.world.gen.level0.Level0Constants.FLOOR_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.UNDER_FLOOR_Y;

final class Level0SliceRegen {
    record Region(Rect rect, int lowY, int oldTopY, int newTopY, boolean resetRequired) {
        boolean contains(int x, int z) {
            return rect.contains(x, z);
        }

        AABB boundsForRecarve(boolean restoreFullMass) {
            int bottom = restoreFullMass ? BOTTOM_CAP_Y : lowY;
            return new AABB(rect.x0(), bottom, rect.z0(), rect.x1(), Math.max(oldTopY, newTopY) + 1, rect.z1());
        }
    }

    static Level0RegenGeometry.Bounds bounds(Rect rect) {
        return new Level0RegenGeometry.Bounds(rect.x0(), rect.x1() - 1, rect.z0(), rect.z1() - 1);
    }

    static Owner owner(ChunkPos pos) {
        return new Owner(Math.floorDiv(pos.getMinBlockX(), CELL), Math.floorDiv(pos.getMinBlockZ(), CELL));
    }

    static Rect impact(Owner target, int resetMargin, Level0PrefabSlices before, Level0PrefabSlices after) {
        Rect bounds = Rect.cell(target).expanded(resetMargin);
        for (Level0PrefabSlices.Slice raw : new Level0PrefabSlices.Slice[]{before.raw(target), after.raw(target)}) {
            if (raw != null) {
                for (Owner rival : Level0PrefabSlices.possibleOwners(raw.writes())) {
                    var old = before.accepted(rival.x(), rival.z());
                    var next = after.accepted(rival.x(), rival.z());
                    if (!Objects.equals(old, next)) {
                        bounds = bounds.union(Rect.cell(rival));
                        if (old != null) bounds = bounds.union(old.writes());
                        if (next != null) bounds = bounds.union(next.writes());
                    }
                }
            }
        }
        return bounds;
    }

    static List<Region> regions(Rect chunk, Rect ordinary, Owner owner,
                                Map<Owner, Level0PrefabSliceStamp> previous,
                                Map<Owner, Level0PrefabSliceStamp> desired) {
        List<Region> regions = new ArrayList<>();
        if (ordinary != null && ordinary.intersects(chunk)) {
            regions.add(new Region(ordinary.intersection(chunk), FLOOR_Y, CAP_Y, CAP_Y, false));
        }
        if (previous.containsKey(owner) != desired.containsKey(owner)) {
            regions.add(new Region(chunk, FLOOR_Y, CAP_Y, CAP_Y, true));
        }
        var owners = new HashSet<>(previous.keySet());
        owners.addAll(desired.keySet());
        for (Owner key : owners) {
            var old = previous.get(key);
            var next = desired.get(key);
            if (Objects.equals(old, next)) continue;
            if (old != null && old.writes().intersects(chunk)) {
                regions.add(new Region(old.writes().intersection(chunk), Math.min(old.lowY(), UNDER_FLOOR_Y),
                        old.topY(), CAP_Y, true));
            }
            if (next != null && next.writes().intersects(chunk)) {
                regions.add(new Region(next.writes().intersection(chunk), Math.min(next.lowY(), UNDER_FLOOR_Y),
                        CAP_Y, next.topY(), true));
            }
        }
        return regions;
    }
}

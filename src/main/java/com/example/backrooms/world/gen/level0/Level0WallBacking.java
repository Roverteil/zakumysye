package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.level0.Level0Connectors.Connector;
import com.example.backrooms.world.gen.level0.Level0Columns.ColumnComponent;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Slice;

import java.util.BitSet;
import java.util.List;

import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MAX_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MIN_Y;

/** Doorway backing, including columns placed after dressing, without reading live chunks. */
public final class Level0WallBacking {
    @FunctionalInterface
    public interface Columns {
        boolean isFull(int x, int z);
    }

    private static final byte ALL_AIR = (1 << (WALL_MAX_Y - WALL_MIN_Y + 1)) - 1;
    private final Rect bounds;
    private final int depth;
    private final byte[] air;
    private final BitSet columnFeet = new BitSet();

    public Level0WallBacking(Rect bounds) {
        this.bounds = bounds;
        this.depth = bounds.z1() - bounds.z0();
        this.air = new byte[(bounds.x1() - bounds.x0()) * depth];
    }

    private int index(int x, int z) {
        return (x - bounds.x0()) * depth + z - bounds.z0();
    }

    public boolean isFull(int x, int z) {
        int i = checkedIndex(x, z);
        return air[i] == 0 || columnFeet.get(i);
    }

    public boolean isUncoveredFullWall(int x, int z) {
        int i = checkedIndex(x, z);
        return air[i] == 0 && !columnFeet.get(i);
    }

    private int checkedIndex(int x, int z) {
        assert bounds.contains(x, z) : "Backing check outside planned bounds";
        return index(x, z);
    }

    public boolean contains(int x, int z) {
        return bounds.contains(x, z);
    }

    public boolean sameOccupancy(Level0WallBacking other) {
        return other != null && bounds.equals(other.bounds)
                && java.util.Arrays.equals(air, other.air) && columnFeet.equals(other.columnFeet);
    }

    public void set(int x, int z, int y, boolean isAir) {
        if (y < WALL_MIN_Y || y > WALL_MAX_Y || !bounds.contains(x, z)) return;
        int i = index(x, z);
        int bit = 1 << (y - WALL_MIN_Y);
        air[i] = (byte) (isAir ? air[i] | bit : air[i] & ~bit);
    }

    public void fill(Rect rect, int y0, int y1, boolean isAir) {
        int minY = Math.max(y0, WALL_MIN_Y), maxY = Math.min(y1, WALL_MAX_Y);
        if (minY > maxY) return;
        Rect clipped = rect.intersection(bounds);
        int mask = ((1 << (maxY - minY + 1)) - 1) << (minY - WALL_MIN_Y);
        for (int x = clipped.x0(); x < clipped.x1(); x++) {
            for (int z = clipped.z0(); z < clipped.z1(); z++) {
                int i = index(x, z);
                air[i] = (byte) (isAir ? air[i] | mask : air[i] & ~mask);
            }
        }
    }

    public void room(Rect rect, Columns fullBeforeLowering) {
        Rect clipped = rect.intersection(bounds);
        for (int x = clipped.x0(); x < clipped.x1(); x++) {
            for (int z = clipped.z0(); z < clipped.z1(); z++) {
                air[index(x, z)] = fullBeforeLowering.isFull(x, z) ? 0 : ALL_AIR;
            }
        }
    }

    public void carve(Connector connector, List<Slice> slices) {
        Rect writable = bounds.intersection(connector.writeWindow());
        for (var opening : connector.openings()) {
            Rect rect = writable.intersection(opening.bounds());
            for (int x = rect.x0(); x < rect.x1(); x++) {
                for (int z = rect.z0(); z < rect.z1(); z++) {
                    if (Level0PrefabSlices.permitsConnector(slices, connector.source(), x, z)) {
                        air[index(x, z)] = ALL_AIR;
                    }
                }
            }
        }
    }

    public void overlayColumns(List<ColumnComponent> components, List<Slice> slices) {
        for (ColumnComponent component : components) {
            if (!Level0Columns.intersects(component, bounds)) continue;
            Level0Columns.forEachFootprint(component, foot -> {
                Rect clipped = bounds.intersection(foot);
                for (int x = clipped.x0(); x < clipped.x1(); x++) {
                    for (int z = clipped.z0(); z < clipped.z1(); z++) {
                        // Columns write with no owning connector and cannot cover an accepted prefab.
                        if (Level0PrefabSlices.permitsConnector(slices, null, x, z)) {
                            columnFeet.set(index(x, z));
                        }
                    }
                }
            });
        }
    }
}

package com.example.backrooms.world.level0;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Chebyshev rings in the original dx-major, then dz-major candidate order. */
final class Level0RegenCandidates {
    private final ArrayDeque<Spiral> sources = new ArrayDeque<>();
    private final Set<Long> seen = new HashSet<>();

    void addAround(int cx, int cz, int radius) {
        sources.add(new Spiral(cx, cz, radius));
    }

    boolean hasNext() {
        return !sources.isEmpty();
    }

    Long next() {
        Spiral source = sources.getFirst();
        long key = source.next();
        if (source.r > source.radius) sources.removeFirst();
        // A duplicate still costs one scheduler step.
        return seen.add(key) ? key : null;
    }

    private static final class Spiral {
        final int cx, cz, radius;
        int r, dx, dz;

        Spiral(int cx, int cz, int radius) {
            this.cx = cx;
            this.cz = cz;
            this.radius = radius;
        }

        long next() {
            long key = ((long) (cx + dx) << 32) | ((cz + dz) & 0xffffffffL);
            if (dz < r) {
                dz = dx == -r || dx == r ? dz + 1 : r;
            } else if (dx < r) {
                dx++;
                dz = -r;
            } else {
                r++;
                dx = dz = -r;
            }
            return key;
        }
    }
}

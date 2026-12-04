package com.example.backrooms.world.level0;

import java.util.Set;

/** Chebyshev rings in the original dx-major, then dz-major candidate order. */
final class Level0RegenCandidates {
    private Level0RegenCandidates() {
    }

    static void addAround(Set<Long> ordered, int cx, int cz, int radius) {
        ordered.add(key(cx, cz));
        for (int r = 1; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx == -r || dx == r) {
                    for (int dz = -r; dz <= r; dz++) {
                        ordered.add(key(cx + dx, cz + dz));
                    }
                } else {
                    ordered.add(key(cx + dx, cz - r));
                    ordered.add(key(cx + dx, cz + r));
                }
            }
        }
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }
}

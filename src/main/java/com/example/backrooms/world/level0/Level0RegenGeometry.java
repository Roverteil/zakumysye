package com.example.backrooms.world.level0;

/** Bounds only; this does not attempt to model phase-dependent connector/column halves. */
final class Level0RegenGeometry {
    private Level0RegenGeometry() {
    }

    record Bounds(int x0, int x1, int z0, int z1) {
        // All bounds here are inclusive; prefab inputs below are half-open.
        Bounds wholeChunks() {
            return new Bounds(Math.floorDiv(x0, 16) * 16, Math.floorDiv(x1, 16) * 16 + 15,
                    Math.floorDiv(z0, 16) * 16, Math.floorDiv(z1, 16) * 16 + 15);
        }

        boolean near(double x, double z, double distance) {
            if (x >= x0 && x < (double) x1 + 1 && z >= z0 && z < (double) z1 + 1) {
                return true;
            }
            double dx = Math.max(x0 - x, Math.max(0, x - ((double) x1 + 1)));
            double dz = Math.max(z0 - z, Math.max(0, z - ((double) z1 + 1)));
            return dx * dx + dz * dz < distance * distance;
        }
    }

    static Bounds resetBounds(int cx, int cz, int cell, int margin, int[] oldFp, int[] newFp) {
        int x0 = cx * cell - margin;
        int x1 = cx * cell + cell - 1 + margin;
        int z0 = cz * cell - margin;
        int z1 = cz * cell + cell - 1 + margin;
        for (int[] fp : new int[][]{oldFp, newFp}) {
            if (fp != null) {
                x0 = Math.min(x0, fp[0] - 2);
                x1 = Math.max(x1, fp[2] + 1);
                z0 = Math.min(z0, fp[1] - 2);
                z1 = Math.max(z1, fp[3] + 1);
            }
        }
        return new Bounds(x0, x1, z0, z1);
    }

    static boolean cellIntersectsChunk(int cx, int cz, int cell, int chunkX, int chunkZ) {
        return cx * cell <= chunkX * 16 + 15 && cx * cell + cell - 1 >= chunkX * 16
                && cz * cell <= chunkZ * 16 + 15 && cz * cell + cell - 1 >= chunkZ * 16;
    }
}

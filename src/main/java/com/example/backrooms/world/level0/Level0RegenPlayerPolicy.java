package com.example.backrooms.world.level0;

/** Player guards intentionally differ between a proposed bump and stale-slice catch-up. */
final class Level0RegenPlayerPolicy {
    private Level0RegenPlayerPolicy() {
    }

    static boolean blocksProposedBump(double x, double z, double playerNear,
                                      int centerX, int centerZ, int[] roomRect, int[] prefab) {
        // Current roomRectOf is half-open. Occupancy is an absolute veto, NOT
        // playerNear distance from the rect: do not add a new exterior halo.
        if (x >= roomRect[0] && x < roomRect[2] && z >= roomRect[1] && z < roomRect[3]) {
            return true;
        }
        double nearSquared = playerNear * playerNear;
        double dx = x - centerX;
        double dz = z - centerZ;
        if (dx * dx + dz * dz < nearSquared) {
            return true;
        }
        if (prefab != null) {
            // Preserve the legacy prefab-distance calculation, including its
            // last-block convention outside the exclusive maximum edge.
            double ex = x < prefab[0] ? prefab[0] - x : (x >= prefab[2] ? x - (prefab[2] - 1) : 0);
            double ez = z < prefab[1] ? prefab[1] - z : (z >= prefab[3] ? z - (prefab[3] - 1) : 0);
            return ex * ex + ez * ez < nearSquared;
        }
        return false;
    }

    static boolean blocksCatchup(double x, double z, double playerNear,
                                  Level0RegenGeometry.Bounds writeBounds) {
        return writeBounds.near(x, z, playerNear);
    }
}

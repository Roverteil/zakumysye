package com.example.backrooms.world.gen.level0;

/** Converts longitudinal and transverse ranges to a world-space XZ box without reading blocks. */
final class Level0LampGeometry {
    /**
     * All ranges are inclusive. stretch extends only the longitudinal axis;
     * do not mix its world coordinates with the transverse span.
     * Returns {x0, x1, z0, z1, mode}.
     */
    static int[] box(boolean axisX, int roomSide, int farSide, int across0, int across1,
                     int[] stretch, int mode) {
        int along0 = Math.min(roomSide, farSide);
        int along1 = Math.max(roomSide, farSide);
        if (stretch != null) {
            along0 = Math.min(along0, Math.min(stretch[0], stretch[1]));
            along1 = Math.max(along1, Math.max(stretch[0], stretch[1]));
        }
        int lo = Math.min(across0, across1);
        int hi = Math.max(across0, across1);
        return axisX ? new int[]{along0, along1, lo, hi, mode}
                : new int[]{lo, hi, along0, along1, mode};
    }

    private Level0LampGeometry() {
    }
}

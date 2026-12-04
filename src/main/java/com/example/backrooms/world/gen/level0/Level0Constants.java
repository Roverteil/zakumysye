package com.example.backrooms.world.gen.level0;

/**
 * Central definitions for Level 0 heights and grid constants.
 * Derive new heights from these constants, not from absolute Y values of the old base.
 */
public final class Level0Constants {
    /**
     * Raised base for deep prefabs: mass at y=1..29, bottom cap at y=0.
     * Pits cut through both the mass and the cap into the void.
     */
    public static final int BASE_LIFT = 30;
    public static final int FLOOR_Y = 1 + BASE_LIFT;
    public static final int WALL_MIN_Y = 2 + BASE_LIFT;
    public static final int WALL_MAX_Y = 5 + BASE_LIFT;
    public static final int CEIL_Y = 6 + BASE_LIFT;
    public static final int CAP_Y = 7 + BASE_LIFT;
    /** Reality failure layer below the floor; pits cut through this cap too. */
    public static final int UNDER_FLOOR_Y = FLOOR_Y - 1;
    /** Bottom reality failure cap at the dimension's min_y; 0 is valid. */
    public static final int BOTTOM_CAP_Y = 0;

    /** Room grid cell size in blocks (2x2 chunks). */
    public static final int CELL = 32;
    /** Cells within this Chebyshev radius of (0,0) form the permanent, always-clear spawn area. */
    public static final int SPAWN_STABLE_CELLS = 1;

    /** Cell edge directions: 0=east, 1=south, 2=west, 3=north. */
    public static final int[][] DIRS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    /** Upper limit on the declared prefab height H. */
    public static final int PREFAB_MAX_HEIGHT = 200;
    /** Limit on the declared prefab depth D: the floor and cap must fit below the origin. */
    public static final int PREFAB_MAX_DEPTH = 29;
    /** Minimum NBT origin Y that leaves room for the floor and reality failure cap. */
    public static final int PREFAB_MIN_ORIGIN_Y = 2;
    /** Upper limit on the prefab top (dimension height). */
    public static final int PREFAB_MAX_TOP_Y = 255;

    private Level0Constants() {
    }
}

package com.example.backrooms.world.gen;

/**
 * Generation style IDs. A style defines a palette, room pool, and biome.
 * Add a constant here for each new sublevel; reuse the generator and palette code.
 */
public class LevelStyles {
    /** Classic Level 0: yellow wallpaper, yellow carpet, and buzzing lamps. */
    public static final String LEVEL0 = "backrooms:level0";
    /** Icy Rooms sublevel. */
    public static final String ICY_ROOMS = "backrooms:icy_rooms";

    private LevelStyles() {
    }
}

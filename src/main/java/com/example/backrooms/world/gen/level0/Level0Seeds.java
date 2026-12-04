package com.example.backrooms.world.gen.level0;

import net.minecraft.util.RandomSource;

/**
 * Level 0 RNG math: deterministic seed hash and named salts.
 * Salts separate independent streams. Their values and roll order are compatibility
 * contracts; a pure hash does not make block-state-dependent placement deterministic.
 */
public final class Level0Seeds {
    /** Salt for the forked prefab rarity roll; leaves the main stream untouched. */
    public static final int PREFAB_ROLL_SALT = 9400;

    /** Hall column salts: independent streams per component. */
    public static final int COLUMN_TRIGGER_SALT = 9310;
    public static final int COLUMN_ORIENT_SALT = 9311;
    public static final int COLUMN_FOOT_SALT = 9312;
    public static final int COLUMN_BAND_SALT = 9313;
    public static final int COLUMN_WALK_SALT = 9314;
    public static final int COLUMN_JITTER_SALT = 9315;
    public static final int COLUMN_NEXT_SALT = 9316;
    public static final int COLUMN_SAME_SALT = 9317;
    public static final int COLUMN_DECOR_SALT = 9318;

    /** Lamp salts: split, ceiling, traps, and grid. */
    public static final int LAMP_SPLIT_SALT = 9280;
    public static final int LAMP_CEIL_SALT = 9230;
    public static final int LAMP_TRAP_SALT = 9220;
    public static final int LAMP_TRAP_FLICKER_SALT = 9240;
    public static final int GRID_X_STEP_SALT = 9270;
    public static final int GRID_Z_STEP_SALT = 9271;
    public static final int GRID_OX_LEN_SALT = 9272;
    public static final int GRID_OX_STEP_SALT = 9273;
    public static final int GRID_OZ_LEN_SALT = 9274;
    public static final int GRID_OZ_STEP_SALT = 9275;

    /** Lamp mode salts: whole room and slot corridor. */
    public static final int LAMP_ROOM_MODE_SALT = 9250;
    public static final int LAMP_HALL_MODE_SALT = 9260;

    /**
     * Hashes (seed, cx, cz, phase) into the initial RNG state.
     * The same inputs produce the same stream regardless of call order.
     */
    public static long mixSeed(long seed, int cx, int cz, int phase) {
        long h = seed + (long) cx * 341873128712L + (long) cz * 132897987541L + (long) phase * 1013904223L;
        h ^= h >>> 13;
        h *= 0x9E3779B97F4A7C15L;
        h ^= h >>> 29;
        return h;
    }

    /** First cell nextFloat (prefab attempt roll), shared by readers and locate. */
    public static float firstFloatOf(long worldSeed, int ccx, int ccz, int phase) {
        return RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase)).nextFloat();
    }

    private Level0Seeds() {
    }
}

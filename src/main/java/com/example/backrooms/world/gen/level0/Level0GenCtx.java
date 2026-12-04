package com.example.backrooms.world.gen.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;

/**
 * Level config bound in a ThreadLocal for generation, regen, and debug; otherwise uses the Java fallback.
 */
public final class Level0GenCtx {
    /** The fallback need not match the shipped level YAML. */
    public static LevelConfig cfg() {
        return BackroomsConfig.current();
    }

    private Level0GenCtx() {
    }
}

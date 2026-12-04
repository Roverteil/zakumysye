package com.example.backrooms.world.level0;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Shared logger for Level 0.
 * Level0Log.debug/info/warn("...") uses the console prefix [backrooms/level0].
 */
public final class Level0Log {
    public static final Logger LOG = LogManager.getLogger("backrooms/level0");

    private Level0Log() {
    }

    public static void debug(String msg, Object... args) {
        if (com.example.backrooms.config.BackroomsConfig.isDebugLogging()) {
            // Like config diagnostics, explicit debugLogging must work at INFO too.
            LOG.info(msg, args);
        }
    }

    public static void info(String msg, Object... args) {
        LOG.info(msg, args);
    }

    public static void warn(String msg, Object... args) {
        LOG.warn(msg, args);
    }
}

package com.example.backrooms.world.gen;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/** API tests run on the mapped Minecraft/Forge runtime classpath; no server or world is started. */
public final class GenerationTestSupport {
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    public static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private GenerationTestSupport() {
    }
}

package com.example.backrooms.world;

import com.example.backrooms.Backrooms;
import com.example.backrooms.world.gen.LevelStyles;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.Map;

/**
 * Mod dimension keys and aliases for the /backrooms teleport command.
 * Each new sublevel needs a key, an alias, and a generation style mapping.
 */
public class ModDimensions {
    public static final ResourceKey<Level> LEVEL0 =
            ResourceKey.create(Registries.DIMENSION, new ResourceLocation(Backrooms.MOD_ID, "level0"));
    public static final ResourceKey<Level> ICY_ROOMS =
            ResourceKey.create(Registries.DIMENSION, new ResourceLocation(Backrooms.MOD_ID, "icy_rooms"));

    /** Maps a command alias to a dimension. */
    public static final Map<String, ResourceKey<Level>> ALIASES = Map.of(
            "level0", LEVEL0,
            "level0_icyrooms", ICY_ROOMS
    );

    /** Generation style for the dimension; null for dimensions outside the mod, where instability does not apply. */
    public static String styleFor(ResourceKey<Level> dimension) {
        if (LEVEL0.equals(dimension)) {
            return LevelStyles.LEVEL0;
        }
        if (ICY_ROOMS.equals(dimension)) {
            return LevelStyles.ICY_ROOMS;
        }
        return null;
    }

    private ModDimensions() {
    }
}

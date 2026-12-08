package com.example.backrooms.world.gen.level0;

import java.util.function.Predicate;

import static com.example.backrooms.world.gen.level0.Level0Constants.BOTTOM_CAP_Y;

/** Description of a prefab slice actually written to a chunk. Phase zero is explicit. */
public record Level0PrefabSliceStamp(Level0PrefabSlices.Owner owner, int phase,
                                      Level0PrefabSlices.Rect writes, int lowY, int topY) {
    public static Level0PrefabSliceStamp of(long seed, Level0PrefabSlices.Slice slice,
                                            Predicate<Level0PrefabSlices.Slice> opensBottomShaft) {
        int x = slice.owner().x();
        int z = slice.owner().z();
        int phase = slice.phase();
        int lowY = Level0Prefabs.prefabLowYOf(seed, x, z, phase);
        if (lowY > BOTTOM_CAP_Y && opensBottomShaft.test(slice)) lowY = BOTTOM_CAP_Y;
        return new Level0PrefabSliceStamp(slice.owner(), phase, slice.writes(), lowY,
                Level0Prefabs.prefabTopYOf(seed, x, z, phase));
    }
}

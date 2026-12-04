package com.example.backrooms.world.gen.level0;

/** Description of a prefab slice actually written to a chunk. Phase zero is explicit. */
public record Level0PrefabSliceStamp(Level0PrefabSlices.Owner owner, int phase,
                                     Level0PrefabSlices.Rect writes, int lowY, int topY) {
    public static Level0PrefabSliceStamp of(long seed, Level0PrefabSlices.Slice slice) {
        int x = slice.owner().x();
        int z = slice.owner().z();
        int phase = slice.phase();
        return new Level0PrefabSliceStamp(slice.owner(), phase, slice.writes(),
                Level0Prefabs.prefabLowYOf(seed, x, z, phase), Level0Prefabs.prefabTopYOf(seed, x, z, phase));
    }
}

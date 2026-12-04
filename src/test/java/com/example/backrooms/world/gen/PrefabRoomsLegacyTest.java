package com.example.backrooms.world.gen;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;

public final class PrefabRoomsLegacyTest {
    public static void main(String[] args) {
        for (long seed : new long[]{0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE, 3845, 10043}) {
            RandomSource actual = RandomSource.create(seed);
            RandomSource reference = RandomSource.create(seed);
            for (int i = 0; i < 1024; i++) {
                float f = reference.nextFloat();
                var got = PrefabRooms.pick(actual);
                var expected = f < 0.18f ? PrefabRooms.PILLAR_ROOM : f < 0.30f ? PrefabRooms.CROSS_ROOM : null;
                check(got.orElse(null) == expected, "legacy thresholds changed");
                check(actual.nextLong() == reference.nextLong(), "pick must consume exactly one nextFloat");
            }
        }
        check(PrefabRooms.rotationLegacy(true) == Rotation.NONE, "legacy true rotation");
        check(PrefabRooms.rotationLegacy(false) == Rotation.CLOCKWISE_180, "legacy false rotation");
        check(PrefabRooms.rotationFromBits(true, true) == Rotation.NONE, "TT");
        check(PrefabRooms.rotationFromBits(true, false) == Rotation.CLOCKWISE_90, "TF");
        check(PrefabRooms.rotationFromBits(false, true) == Rotation.CLOCKWISE_180, "FT");
        check(PrefabRooms.rotationFromBits(false, false) == Rotation.COUNTERCLOCKWISE_90, "FF");
        System.out.println("PrefabRoomsLegacyTest: PASS");
    }
}

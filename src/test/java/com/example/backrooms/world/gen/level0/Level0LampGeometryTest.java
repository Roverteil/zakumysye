package com.example.backrooms.world.gen.level0;

import java.util.Arrays;

/** Pure Java 17 regression test; no Minecraft bootstrap, JUnit or enabled assertions required. */
public final class Level0LampGeometryTest {
    public static void main(String[] args) {
        check(new int[]{3220, 3235, 10, 20, 3},
                Level0LampGeometry.box(true, 3220, 3233, 10, 20, new int[]{3234, 3235}, 3));
        check(new int[]{10, 20, 3220, 3235, 2},
                Level0LampGeometry.box(false, 3220, 3233, 10, 20, new int[]{3234, 3235}, 2));
        check(new int[]{-3235, -3220, 10, 20, 1},
                Level0LampGeometry.box(true, -3220, -3233, 20, 10, new int[]{-3235, -3234}, 1));
        check(new int[]{-20, -10, -3235, -3220, 3},
                Level0LampGeometry.box(false, -3220, -3233, -20, -10, new int[]{-3235, -3234}, 3));
        check(new int[]{-10, 5, 1000, 1002, 0},
                Level0LampGeometry.box(true, 5, -10, 1002, 1000, null, 0));
        check(new int[]{1000, 1002, -10, 5, 0},
                Level0LampGeometry.box(false, 5, -10, 1000, 1002, null, 0));

        int[] stretch = {40, 35};
        check(new int[]{10, 40, -9, -7, 1},
                Level0LampGeometry.box(true, 10, 33, -9, -7, stretch, 1));
        check(new int[]{40, 35}, stretch); // helper must not mutate the caller's plan
        for (int x : new int[]{-10000, -33, 0, 33, 10000}) {
            for (int z : new int[]{-20000, -5, 5, 20000}) {
                int[] a = Level0LampGeometry.box(true, x, x + 13, z, z + 10,
                        new int[]{x + 14, x + 16}, 2);
                int[] b = Level0LampGeometry.box(false, x, x + 13, z, z + 10,
                        new int[]{x + 14, x + 16}, 2);
                check(new int[]{x, x + 16, z, z + 10, 2}, a);
                check(new int[]{a[2], a[3], a[0], a[1], a[4]}, b);
            }
        }
        System.out.println("Level0LampGeometryTest: PASS");
    }

    private static void check(int[] expected, int[] actual) {
        if (!Arrays.equals(expected, actual)) {
            throw new AssertionError("expected " + Arrays.toString(expected) + ", got " + Arrays.toString(actual));
        }
    }
}

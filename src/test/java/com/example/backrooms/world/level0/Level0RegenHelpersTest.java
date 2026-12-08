package com.example.backrooms.world.level0;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Pure Java 17; no Minecraft, JUnit or bootstrap. */
public final class Level0RegenHelpersTest {
    public static void main(String[] args) {
        candidates();
        relight();
        bounds();
        System.out.println("Level0RegenHelpersTest: PASS");
    }

    private static void candidates() {
        for (int radius = 0; radius <= 32; radius++) {
            Set<Long> expected = new LinkedHashSet<>();
            List<Long> actual = new ArrayList<>();
            var candidates = new Level0RegenCandidates();
            for (int[] p : new int[][]{{0, 0}, {-7, 9}, {0, 0}, {3, -2}}) {
                for (int r = 0; r <= radius; r++) {
                    for (int dx = -r; dx <= r; dx++) {
                        for (int dz = -r; dz <= r; dz++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) == r) {
                                expected.add(((long) (p[0] + dx) << 32) | ((p[1] + dz) & 0xffffffffL));
                            }
                        }
                    }
                }
                candidates.addAround(p[0], p[1], radius);
            }
            int steps = 0;
            while (candidates.hasNext()) {
                Long key = candidates.next();
                if (key != null) actual.add(key);
                steps++;
            }
            check(steps == 4 * (2 * radius + 1) * (2 * radius + 1), "each raw candidate must cost one step");
            check(new ArrayList<>(expected).equals(actual),
                    "candidate order/dedup changed at radius=" + radius);
        }
    }

    private static void relight() {
        Level0RelightQueue<String> queue = new Level0RelightQueue<>();
        List<String> ran = new ArrayList<>();
        queue.add(100, "first");
        queue.add(100, "same-tick");
        queue.add(105, "later");
        for (int tick = 100; tick < 140; tick++) queue.drain(tick, ran::add);
        check(ran.isEmpty(), "relight executed before +40 ticks");
        queue.drain(140, ran::add);
        check(ran.equals(List.of("first", "same-tick")), "deadline or FIFO");
        queue.drain(145, ran::add);
        check(ran.equals(List.of("first", "same-tick", "later")), "later deadline");
        queue.add(150, "old-world");
        queue.clear();
        queue.add(0, "new-world");
        queue.drain(39, ran::add);
        check(ran.size() == 3, "lifecycle reset leaked a task");
        queue.drain(40, ran::add);
        check(ran.get(3).equals("new-world"), "new world deadline");
        int tick = Integer.MAX_VALUE - 10;
        queue.add(tick, "wrap");
        queue.drain(tick + 39, ran::add);
        check(ran.size() == 4, "int wrap fired early");
        queue.drain(tick + 40, ran::add);
        check(ran.get(4).equals("wrap"), "int wrap lost task");
    }

    private static void bounds() {
        var base = Level0RegenGeometry.resetBounds(0, -1, 32, 0, null, null);
        check(base.equals(new Level0RegenGeometry.Bounds(0, 31, -32, -1)), "inclusive cell end (-1)");
        check(base.equals(base.wholeChunks()), "aligned bounds must not add a chunk");
        var padded = Level0RegenGeometry.resetBounds(-1, 1, 32, 2, null, null);
        check(padded.equals(new Level0RegenGeometry.Bounds(-34, 1, 30, 65)), "margin both sides");
        int[] oldFp = {-80, -10, -48, 20};
        int[] newFp = {40, 50, 96, 100};
        var union = Level0RegenGeometry.resetBounds(0, 0, 32, 0, oldFp, newFp);
        check(union.equals(new Level0RegenGeometry.Bounds(-82, 97, -12, 101)), "old/new union +2");
        check(union.equals(Level0RegenGeometry.resetBounds(0, 0, 32, 0, newFp, oldFp)), "phase symmetry");
        check(base.near(4, -20, 0), "inside write-set always protected");
        check(!base.near(40, -20, 8) && base.near(39.9, -20, 8), "playerNear at write edge");
        check(Level0RegenGeometry.cellIntersectsChunk(-1, 1, 32, -2, 2), "negative owner slice");
        check(!Level0RegenGeometry.cellIntersectsChunk(-1, 1, 32, 0, 2), "foreign connector is not full interior");
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

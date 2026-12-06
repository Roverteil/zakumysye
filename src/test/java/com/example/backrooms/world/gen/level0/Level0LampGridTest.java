package com.example.backrooms.world.gen.level0;

import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static com.example.backrooms.world.gen.level0.Level0Seeds.*;

public final class Level0LampGridTest {
    private static final int LEGACY_CAP = 200_000;

    public static void main(String[] args) throws InterruptedException {
        checkLegacyRanges();
        checkLegacyBoundaries();
        checkShuffledQueries();
        checkChunkSeams();
        checkConcurrentQueries();
        System.out.println("Level0LampGridTest: PASS");
    }

    private static void checkLegacyRanges() {
        for (long seed : new long[]{0, 1, -1, 42, -7_812_349_885L, Long.MIN_VALUE, Long.MAX_VALUE}) {
            Level0LampGrid grid = new Level0LampGrid(seed);
            for (boolean x : new boolean[]{true, false}) {
                for (Range range : List.of(new Range(-231, -128), new Range(-37, 39),
                        new Range(0, 0), new Range(1, 1), new Range(167, 274),
                        new Range(-19_921, -19_752), new Range(54_321, 54_450))) {
                    expected(seed, x, range, true).check(grid);
                }
            }
        }
    }

    private static void checkLegacyBoundaries() {
        Level0LampGrid grid = new Level0LampGrid(0);
        checkLineBoundary(grid, true, -1_000_225, -1);
        checkLineBoundary(grid, true, 999_905, 1);
        checkLineBoundary(grid, false, -1_000_147, -1);
        checkLineBoundary(grid, false, 999_768, 1);
        checkJogBoundary(grid, true, -1_998_840, -1, 1, -1_998_853, 0);
        checkJogBoundary(grid, false, 1_999_261, 1, -2, 1_999_267, -1);
    }

    private static void checkLineBoundary(Level0LampGrid grid, boolean xAxis, int boundary, int outward) {
        Range window = new Range(boundary - 35, boundary + 35);
        Range oldPart = outward < 0 ? new Range(boundary, window.hi) : new Range(window.lo, boundary);
        int[] capped = referenceLines(0, xAxis, window, true);
        int[] extended = referenceLines(0, xAxis, window, false);
        require(capped[outward < 0 ? 0 : capped.length - 1] == boundary, "wrong old line cap");
        require(extended.length > capped.length, "line fixture must extend past the old cap");
        checkArray("Lines straddling old cap " + boundary, extended, grid.lines(xAxis, window.lo, window.hi));
        checkArray("Lines through old cap " + boundary, capped, grid.lines(xAxis, oldPart.lo, oldPart.hi));
        checkArray("Line exactly at old cap " + boundary, new int[]{boundary}, grid.lines(xAxis, boundary, boundary));
    }

    private static void checkJogBoundary(Level0LampGrid grid, boolean xLines, int boundary, int outward,
                                         int carried, int nextTransition, int nextValue) {
        Range window = new Range(boundary - 40, boundary + 40);
        Range oldPart = outward < 0 ? new Range(boundary, window.hi) : new Range(window.lo, boundary);
        int[] capped = referenceOffsets(0, xLines, window, true);
        int[] extended = referenceOffsets(0, xLines, window, false);
        int edge = boundary - window.lo;
        // A zero restart would lose the nonzero state; OZ also hits its clamp on the first new zone.
        require(capped[edge] == carried && capped[edge + outward] == 0
                        && extended[edge + outward] == carried && extended[nextTransition - window.lo] == nextValue,
                "wrong jog carry fixture at " + boundary);
        checkArray("jogs straddling old cap " + boundary, extended, grid.offsets(xLines, window.lo, window.hi));
        checkArray("jogs through old cap " + boundary,
                Arrays.copyOfRange(capped, oldPart.lo - window.lo, oldPart.hi - window.lo + 1),
                grid.offsets(xLines, oldPart.lo, oldPart.hi));
    }

    private static void checkShuffledQueries() {
        Level0LampGrid grid = new Level0LampGrid(0);
        List<Sample> samples = new ArrayList<>();
        for (boolean x : new boolean[]{true, false}) {
            for (Range range : List.of(new Range(-2_230_016, -2_229_917), new Range(2_230_000, 2_230_099),
                    new Range(-1_234_592, -1_234_549), new Range(1_234_554, 1_234_609),
                    new Range(-4_301, 4_317), new Range(-4_100, -4_080),
                    new Range(4_080, 4_100), new Range(-11, 12))) {
                samples.add(expected(0, x, range, false));
            }
        }
        Random order = new Random(0x5EED);
        for (int pass = 0; pass < 2; pass++) {
            Collections.shuffle(samples, order);
            for (Sample sample : samples) {
                sample.check(grid);
            }
        }
    }

    private static void checkChunkSeams() {
        checkArea(1, -16, -16, false);
        checkArea(1, -16, -16, true);
        checkArea(0, 2_230_000, -2_230_016, true);
        int margins = checkArea(0, -80, -48, true)
                | checkArea(0, -32, 80, true)
                | checkArea(0, 0, -32, true)
                | checkArea(1, -48, 0, true);
        require(margins == 0b1111, "fixtures must hit both two-block margins on both axes");
    }

    private static void checkConcurrentQueries() throws InterruptedException {
        Level0LampGrid grid = new Level0LampGrid(7);
        List<Sample> samples = List.of(expected(7, true, new Range(-850_030, -850_000), false),
                expected(7, true, new Range(-320, 320), false),
                expected(7, true, new Range(620_000, 620_030), false),
                expected(7, false, new Range(280_000, 280_023), false));
        Thread[] threads = new Thread[8];
        Throwable[] errors = new Throwable[threads.length];
        for (int i = 0; i < threads.length; i++) {
            int thread = i;
            threads[i] = new Thread(() -> {
                try {
                    for (int j = 0; j < 80; j++) samples.get((thread + j) % samples.size()).check(grid);
                } catch (Throwable ex) {
                    errors[thread] = ex;
                }
            });
        }
        for (Thread thread : threads) thread.start();
        for (Thread thread : threads) thread.join();
        for (Throwable error : errors) {
            if (error != null) throw new AssertionError("Concurrent grid query diverged", error);
        }
    }

    private static int checkArea(long seed, int startX, int startZ, boolean jitter) {
        int[] xLines = referenceLines(seed, true, new Range(startX - 2, startX + 33), false);
        int[] zLines = referenceLines(seed, false, new Range(startZ - 2, startZ + 33), false);
        int[] ox = referenceOffsets(seed, true, new Range(startZ, startZ + 31), false);
        int[] oz = referenceOffsets(seed, false, new Range(startX, startX + 31), false);
        int margins = 0;
        for (int minX = startX; minX < startX + 32; minX += 16) {
            for (int minZ = startZ; minZ < startZ + 32; minZ += 16) {
                Level0LampGrid.ChunkGrid grid = Level0LampGrid.atChunk(seed, minX, minZ, jitter);
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        int wx = minX + x;
                        int wz = minZ + z;
                        int joggedX = wx + ox[wz - startZ];
                        int joggedZ = wz + oz[wx - startX];
                        boolean expected = jitter
                                ? Arrays.binarySearch(xLines, joggedX) >= 0 && Arrays.binarySearch(zLines, joggedZ) >= 0
                                : Math.floorMod(wx, 5) == 0 && Math.floorMod(wz, 5) == 0;
                        if (grid.matches(x, z) != expected) {
                            throw new AssertionError("wrong chunk grid at (" + wx + ", " + wz + ") for seed "
                                    + seed + ", jitter=" + jitter + ", expected " + expected);
                        }
                        if (jitter && expected) {
                            if (joggedX == minX - 2) margins |= 0b0001;
                            if (joggedX == minX + 17) margins |= 0b0010;
                            if (joggedZ == minZ - 2) margins |= 0b0100;
                            if (joggedZ == minZ + 17) margins |= 0b1000;
                        }
                    }
                }
            }
        }
        return margins;
    }

    private static Sample expected(long seed, boolean x, Range range, boolean capped) {
        return new Sample(seed, x, range, referenceLines(seed, x, range, capped),
                referenceOffsets(seed, x, range, capped));
    }

    // Slow reference: replay the old origin walks directly, optionally omitting only the cap.
    private static int[] referenceLines(long seed, boolean xAxis, Range range, boolean capped) {
        int salt = xAxis ? GRID_X_STEP_SALT : GRID_Z_STEP_SALT;
        List<Integer> lines = new ArrayList<>();
        if (range.contains(0)) {
            lines.add(0);
        }
        for (int direction : new int[]{-1, 1}) {
            int position = 0;
            for (int step = 0; (!capped || step < LEGACY_CAP)
                    && (direction < 0 ? position > range.lo : position < range.hi); step++) {
                int index = direction < 0 ? -step - 1 : step;
                float roll = RandomSource.create(mixSeed(seed, index, salt, 0)).nextFloat();
                int spacing = roll < 0.05f ? 4 : roll < 0.10f ? 6 : 5;
                position += direction * spacing;
                if (range.contains(position)) {
                    lines.add(position);
                }
            }
        }
        return lines.stream().mapToInt(Integer::intValue).sorted().toArray();
    }

    private static int[] referenceOffsets(long seed, boolean xLines, Range range, boolean capped) {
        int lenSalt = xLines ? GRID_OX_LEN_SALT : GRID_OZ_LEN_SALT;
        int stepSalt = xLines ? GRID_OX_STEP_SALT : GRID_OZ_STEP_SALT;
        int[] offsets = new int[range.hi - range.lo + 1];
        for (int direction : new int[]{-1, 1}) {
            int edge = 0;
            int offset = 0;
            int zone = direction < 0 ? -1 : 0;
            while (direction < 0 ? edge > range.lo : edge <= range.hi) {
                if (capped && Math.abs(zone) > LEGACY_CAP) {
                    break;
                }
                int length = 5 + RandomSource.create(mixSeed(seed, zone, lenSalt, 0)).nextInt(11);
                if (zone != 0) {
                    int jog = RandomSource.create(mixSeed(seed, zone, stepSalt, 0)).nextInt(3) - 1;
                    offset = Math.max(-2, Math.min(2, offset + jog));
                }
                int end = edge + direction * length;
                int from = Math.max(range.lo, Math.min(edge, end));
                int to = Math.min(range.hi + 1, Math.max(edge, end));
                if (from < to) {
                    Arrays.fill(offsets, from - range.lo, to - range.lo, offset);
                }
                edge = end;
                zone += direction;
            }
        }
        return offsets;
    }

    private static void require(boolean expected, String message) {
        if (!expected) {
            throw new AssertionError(message);
        }
    }

    private static void checkArray(String description, int[] expected, int[] actual) {
        int mismatch = Arrays.mismatch(expected, actual);
        if (mismatch >= 0) {
            String wanted = mismatch < expected.length ? Integer.toString(expected[mismatch]) : "<end>";
            String got = mismatch < actual.length ? Integer.toString(actual[mismatch]) : "<end>";
            throw new AssertionError(description + " at index " + mismatch + ": expected " + wanted + ", got " + got);
        }
    }

    private record Range(int lo, int hi) {
        private boolean contains(int coordinate) {
            return lo <= coordinate && coordinate <= hi;
        }
    }

    private record Sample(long seed, boolean x, Range range, int[] lines, int[] offsets) {
        private void check(Level0LampGrid grid) {
            String axis = x ? "X" : "Z";
            String description = " for seed " + seed + " in " + range;
            checkArray(axis + " lines" + description, lines, grid.lines(x, range.lo, range.hi));
            checkArray(axis + " jogs" + description, offsets, grid.offsets(x, range.lo, range.hi));
        }
    }
}

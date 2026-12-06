package com.example.backrooms.world.gen.level0;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.example.backrooms.world.gen.level0.Level0Seeds.*;

/** Seeded spacing and jogs shared by generation and relamp. */
final class Level0LampGrid {
    private static final int CACHED_SEEDS = 4;
    private static final int CHECKPOINT_STRIDE = 256;
    private static final Map<Long, Level0LampGrid> CACHE = new LinkedHashMap<>(8, 0.75f, true);
    private static final int[] NO_JOG = new int[16];

    private final Axis x;
    private final Axis z;

    Level0LampGrid(long seed) {
        x = new Axis(seed, GRID_X_STEP_SALT, GRID_OX_LEN_SALT, GRID_OX_STEP_SALT);
        z = new Axis(seed, GRID_Z_STEP_SALT, GRID_OZ_LEN_SALT, GRID_OZ_STEP_SALT);
    }

    private static synchronized Level0LampGrid forSeed(long seed) {
        Level0LampGrid grid = CACHE.get(seed);
        if (grid != null) return grid;
        if (CACHE.size() == CACHED_SEEDS) CACHE.remove(CACHE.keySet().iterator().next());
        grid = new Level0LampGrid(seed);
        CACHE.put(seed, grid);
        return grid;
    }

    static ChunkGrid atChunk(long seed, int minX, int minZ, boolean jitter) {
        int xBase = minX - 2, zBase = minZ - 2;
        if (!jitter) {
            return new ChunkGrid(regularMask(xBase), regularMask(zBase), NO_JOG, NO_JOG);
        }
        Level0LampGrid grid = forSeed(seed);
        return new ChunkGrid(mask(grid.lines(true, xBase, xBase + 19), xBase),
                mask(grid.lines(false, zBase, zBase + 19), zBase),
                grid.offsets(true, minZ, minZ + 15), grid.offsets(false, minX, minX + 15));
    }

    static final class ChunkGrid {
        private final int xMask, zMask;
        private final int[] ox, oz;

        private ChunkGrid(int xMask, int zMask, int[] ox, int[] oz) {
            this.xMask = xMask;
            this.zMask = zMask;
            this.ox = ox;
            this.oz = oz;
        }

        boolean matches(int localX, int localZ) {
            return (xMask & 1 << (localX + 2 + ox[localZ])) != 0
                    && (zMask & 1 << (localZ + 2 + oz[localX])) != 0;
        }
    }

    private static int regularMask(int base) {
        int mask = 0;
        for (int i = Math.floorMod(-(long) base, 5); i < 20; i += 5) mask |= 1 << i;
        return mask;
    }

    private static int mask(int[] lines, int base) {
        int mask = 0;
        for (int line : lines) mask |= 1 << (line - base);
        return mask;
    }

    int[] lines(boolean xAxis, int lo, int hi) {
        if (hi < lo) return new int[0];
        Axis axis = xAxis ? x : z;
        // Same seeded stream as RandomSource.create, with a cursor local to this query.
        RandomSource rng = new SingleThreadedRandomSource(0);
        ArrayList<Integer> result = new ArrayList<>();
        if (lo < 0) {
            addLines(axis.negativeLines, Math.max(1L, -(long) hi), -(long) lo, -1, rng, result);
            java.util.Collections.reverse(result);
        }
        if (hi >= 0) addLines(axis.positiveLines, Math.max(0, lo), hi, 1, rng, result);
        return result.stream().mapToInt(Integer::intValue).toArray();
    }

    private static void addLines(Walk walk, long lo, long hi, int sign, RandomSource rng, ArrayList<Integer> out) {
        Cursor c = walk.seek(lo, rng);
        while (c.position <= hi) {
            if (c.position >= lo) out.add((int) (sign * c.position));
            walk.advance(c, walk.end(c, rng), rng);
        }
    }

    int[] offsets(boolean xLines, int lo, int hi) {
        if (hi < lo) return new int[0];
        Axis axis = xLines ? x : z;
        RandomSource rng = new SingleThreadedRandomSource(0);
        int[] out = new int[Math.toIntExact((long) hi - lo + 1)];
        if (lo < 0) {
            // In the negative walk, distance 0 is world coordinate -1.
            copyOffsets(axis.negativeJog, Math.max(0L, -(long) hi - 1), -(long) lo - 1,
                    lo, true, rng, out);
        }
        if (hi >= 0) copyOffsets(axis.positiveJog, Math.max(0, lo), hi, lo, false, rng, out);
        return out;
    }

    private static void copyOffsets(Walk walk, long lo, long hi, int base, boolean negative,
                                    RandomSource rng, int[] out) {
        Cursor c = walk.seek(lo, rng);
        while (c.position <= hi) {
            long end = walk.end(c, rng);
            long start = Math.max(c.position, lo), stop = Math.min(end, hi + 1);
            if (start < stop) {
                int from = (int) ((negative ? -stop : start) - base);
                int to = (int) ((negative ? -start : stop) - base);
                Arrays.fill(out, from, to, c.offset);
            }
            walk.advance(c, end, rng);
        }
    }

    private static final class Axis {
        final Walk positiveLines, negativeLines, positiveJog, negativeJog;

        Axis(long seed, int lineSalt, int lenSalt, int jogSalt) {
            positiveLines = new Walk(seed, lineSalt, 0, false, false);
            negativeLines = new Walk(seed, lineSalt, 0, true, false);
            positiveJog = new Walk(seed, lenSalt, jogSalt, false, true);
            negativeJog = new Walk(seed, lenSalt, jogSalt, true, true);
        }
    }

    private static final class Cursor {
        long position;
        int ordinal;
        int offset;

        Cursor(long position, int ordinal, int offset) {
            this.position = position;
            this.ordinal = ordinal;
            this.offset = offset;
        }

        Cursor copy() {
            return new Cursor(position, ordinal, offset);
        }
    }

    private static final class Walk {
        final long seed;
        final int lengthSalt, jogSalt;
        final boolean negative, jog;
        private final ArrayList<Cursor> checkpoints = new ArrayList<>();
        private final Cursor frontier = new Cursor(0, 0, 0);

        Walk(long seed, int lengthSalt, int jogSalt, boolean negative, boolean jog) {
            this.seed = seed;
            this.lengthSalt = lengthSalt;
            this.jogSalt = jogSalt;
            this.negative = negative;
            this.jog = jog;
            if (negative && jog) frontier.offset = rollJog(0, new SingleThreadedRandomSource(0));
            checkpoints.add(frontier.copy());
        }

        long end(Cursor c, RandomSource rng) {
            rng.setSeed(mixSeed(seed, index(c.ordinal), lengthSalt, 0));
            if (jog) return c.position + 5 + rng.nextInt(11);
            float r = rng.nextFloat();
            return c.position + (r < 0.05f ? 4 : r < 0.10f ? 6 : 5);
        }

        void advance(Cursor c, long end, RandomSource rng) {
            c.position = end;
            c.ordinal++;
            if (jog) c.offset = Math.max(-2, Math.min(2, c.offset + rollJog(c.ordinal, rng)));
        }

        private int index(int ordinal) {
            return negative ? -ordinal - 1 : ordinal;
        }

        private int rollJog(int ordinal, RandomSource rng) {
            rng.setSeed(mixSeed(seed, index(ordinal), jogSalt, 0));
            return rng.nextInt(3) - 1;
        }

        private synchronized Cursor seek(long target, RandomSource rng) {
            if (target >= frontier.position) {
                // Only newly visited coordinates extend this walk; old queries use a checkpoint.
                for (long end = end(frontier, rng); end <= target; end = end(frontier, rng)) {
                    advance(frontier, end, rng);
                    if (frontier.ordinal % CHECKPOINT_STRIDE == 0) checkpoints.add(frontier.copy());
                }
                return frontier.copy();
            }
            int low = 0, high = checkpoints.size();
            while (low + 1 < high) {
                int mid = (low + high) >>> 1;
                if (checkpoints.get(mid).position <= target) low = mid;
                else high = mid;
            }
            return checkpoints.get(low).copy();
        }
    }
}

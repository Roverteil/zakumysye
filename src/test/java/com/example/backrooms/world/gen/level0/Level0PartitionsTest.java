package com.example.backrooms.world.gen.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.world.gen.GenerationTestSupport;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;
import static com.example.backrooms.world.gen.level0.Level0Seeds.mixSeed;

public final class Level0PartitionsTest {
    public static void main(String[] args) {
        GenerationTestSupport.bootstrap();
        check(Level0Partitions.segmentsOk(new int[]{4}, new int[]{4}, 0, 0, 8, 8, 3), "legacy cross fits");
        check(!Level0Partitions.segmentsOk(new int[]{4}, new int[]{4}, 0, 0, 8, 8, 4), "3-wide tail rejects passW=4");
        check(!Level0Partitions.segmentsOk(new int[]{4}, new int[0], 0, 0, 12, 6, 7), "NS-only length");
        check(!Level0Partitions.segmentsOk(new int[0], new int[]{4}, 0, 0, 6, 12, 7), "EW-only length");
        int[][] fallback = Level0Partitions.fallbackPartitions(new int[]{4}, new int[]{4}, 0, 0, 12, 6, 7);
        check(fallback[0].length == 0 && Arrays.equals(fallback[1], new int[]{4}), "fallback must try fitting EW");
        fallback = Level0Partitions.fallbackPartitions(new int[]{4}, new int[]{4}, 0, 0, 6, 6, 7);
        check(fallback[0].length == 0 && fallback[1].length == 0, "no unpierced fallback walls");
        fallback = Level0Partitions.fallbackPartitions(new int[]{4}, new int[]{4}, 0, 0, 12, 12, 3);
        check(Arrays.equals(fallback[0], new int[]{4}) && fallback[1].length == 0, "legacy NS preference");

        int cases = 0;
        for (int passW : new int[]{1, 3, 4, 12, 31}) {
            LevelConfig cfg = LevelConfig.fromMap(Map.of("rooms", Map.of("partitions", Map.of(
                    "passW", passW, "skipP", 0.0, "pairP", 1.0))), "partitions-test");
            BackroomsConfig.bind(cfg);
            try {
                for (long seed = 0; seed < 128; seed++) {
                    for (int[] size : new int[][]{{12, 12}, {24, 12}, {12, 24}, {30, 30}}) {
                        var pl = Level0Partitions.computePartitions(seed, -3, 2, 7,
                                -96, 64, -96 + size[0], 64 + size[1]);
                        if (passW == 31) check(pl == null, "pass wider than both room axes must omit walls");
                        if (pl != null) verifyPasses(pl, passW);
                        if (passW == 3) {
                            verifyLegacyWallsAndPasses(seed, cfg, size[0], size[1], pl);
                        }
                        cases++;
                    }
                }
            } finally {
                BackroomsConfig.unbind();
            }
        }
        // Also cover ordinary defaults (skip/pair probabilities differ from bundled level0.yml).
        BackroomsConfig.bind(LevelConfig.defaults());
        try {
            for (long seed = 0; seed < 256; seed++) {
                var pl = Level0Partitions.computePartitions(seed, -3, 2, 7, -96, 64, -72, 88);
                verifyLegacyWallsAndPasses(seed, LevelConfig.defaults(), 24, 24, pl);
                if (pl != null) verifyPasses(pl, 3);
            }
        } finally {
            BackroomsConfig.unbind();
        }
        System.out.println("Level0PartitionsTest: PASS (" + cases + " width cases + 256 default compatibility cases)");
    }

    private static void verifyPasses(Level0Partitions.PartitionLayout pl, int width) {
        for (int x : pl.nsX) {
            int start = pl.rz0;
            for (int z : pl.ewZ) {
                verifySegment(pl.passes, 1, x, start, z - 1, width);
                start = z + 1;
            }
            verifySegment(pl.passes, 1, x, start, pl.rz1 - 1, width);
        }
        for (int z : pl.ewZ) {
            int start = pl.rx0;
            for (int x : pl.nsX) {
                verifySegment(pl.passes, 0, z, start, x - 1, width);
                start = x + 1;
            }
            verifySegment(pl.passes, 0, z, start, pl.rx1 - 1, width);
        }
    }

    private static void verifySegment(List<int[]> passes, int ns, int fixed, int start, int end, int width) {
        int found = 0;
        for (int[] p : passes) {
            if (p[0] == ns && p[1] == fixed && p[2] >= start && p[3] <= end) {
                check(p[3] - p[2] + 1 == width, "wrong passage width");
                found++;
            }
        }
        check(found == 1, "every wall segment must have exactly one passage: " + start + ".." + end);
    }

    /** Independent pre-fix reference for passW=3, including RNG order and eight-attempt fallback. */
    private static void verifyLegacyWallsAndPasses(long seed, LevelConfig cfg, int w, int d,
                                                   Level0Partitions.PartitionLayout actual) {
        int cx = -3, cz = 2, phase = 7, x0 = -96, z0 = 64, x1 = x0 + w, z1 = z0 + d;
        if (RandomSource.create(mixSeed(seed, cx, cz, 9000 + phase)).nextFloat() < cfg.partSkipP) {
            check(actual == null, "legacy skip");
            return;
        }
        int ns = count(seed, cx, cz, phase, 9010, 9012, w, cfg.partPairP);
        int ew = count(seed, cx, cz, phase, 9011, 9013, d, cfg.partPairP);
        int[] a = {}, b = {};
        RandomSource rn = RandomSource.create(mixSeed(seed, cx * 5 + 1, cz * 5 + 2, 9020 + phase));
        RandomSource re = RandomSource.create(mixSeed(seed, cx * 5 + 3, cz * 5 + 4, 9021 + phase));
        for (int attempt = 0; attempt < 8; attempt++) {
            int[] ca = pick(rn, x0 + 1, x1 - 2, ns);
            int[] cb = pick(re, z0 + 1, z1 - 2, ew);
            if (ca == null || cb == null) continue;
            if (legacySegments(ca, cb, x0, z0, x1, z1)) {
                a = ca; b = cb; break;
            }
            if (attempt == 7) {
                a = ns > 0 ? ca : new int[0];
                b = ns > 0 ? new int[0] : cb;
            }
        }
        if (a.length == 0 && b.length == 0) {
            check(actual == null, "legacy empty layout");
            return;
        }
        check(actual != null && Arrays.equals(a, actual.nsX) && Arrays.equals(b, actual.ewZ),
                "passW=3 must preserve wall positions, seed=" + seed);
        List<int[]> expected = new ArrayList<>();
        RandomSource rp = RandomSource.create(mixSeed(seed, cx * 7 + 5, cz * 7 + 6, 9030 + phase));
        for (int x : a) {
            int s = z0;
            for (int z : b) { passage(expected, rp, 1, x, s, z - 1); s = z + 1; }
            passage(expected, rp, 1, x, s, z1 - 1);
        }
        for (int z : b) {
            int s = x0;
            for (int x : a) { passage(expected, rp, 0, z, s, x - 1); s = x + 1; }
            passage(expected, rp, 0, z, s, x1 - 1);
        }
        check(expected.size() == actual.passes.size(), "legacy passage count");
        for (int i = 0; i < expected.size(); i++) {
            check(Arrays.equals(expected.get(i), actual.passes.get(i)), "legacy passage RNG/order");
        }
    }

    private static int count(long s, int x, int z, int phase, int salt, int secondSalt, int length, double p) {
        if (RandomSource.create(mixSeed(s, x, z, salt + phase)).nextFloat() >= p) return 0;
        return length >= 18 && RandomSource.create(mixSeed(s, x, z, secondSalt + phase)).nextFloat() < p ? 2 : 1;
    }

    private static int[] pick(RandomSource r, int lo, int hi, int count) {
        if (count == 0) return new int[0];
        if (count == 1) return new int[]{lo + r.nextInt(hi - lo + 1)};
        for (int t = 0; t < 8; t++) {
            int a = lo + r.nextInt(hi - lo + 1), b = lo + r.nextInt(hi - lo + 1);
            if (Math.abs(a - b) >= 2) return a < b ? new int[]{a, b} : new int[]{b, a};
        }
        return null;
    }

    private static boolean legacySegments(int[] a, int[] b, int x0, int z0, int x1, int z1) {
        if (a.length == 0 || b.length == 0) return true;
        int start = z0;
        for (int z : b) { if (z - start < 3) return false; start = z + 1; }
        if (z1 - start < 3) return false;
        start = x0;
        for (int x : a) { if (x - start < 3) return false; start = x + 1; }
        return x1 - start >= 3;
    }

    private static void passage(List<int[]> out, RandomSource r, int ns, int fixed, int s, int e) {
        int start = s + r.nextInt(e - s - 1);
        out.add(new int[]{ns, fixed, start, start + 2});
    }
}

package com.example.backrooms.world.gen.level0;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.world.gen.LevelPalettes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.Air;
import static com.example.backrooms.world.gen.level0.Level0BlockOps.setBlockSmart;
import static com.example.backrooms.world.gen.level0.Level0BlockOps.setLocal;
import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Seeds.mixSeed;

/**
 * Level 0 interior partitions and doorway trim.
 * The plan uses coordinates; lowering walls checks neighboring blocks for backing.
 * Connectors carve through partitions afterward.
 */
public final class Level0Partitions {
    /**
     * Room partition layout from (seed, cell, phase, rect), independent of neighboring
     * phases and door slots. Connectors are carved afterward.
     * Generation and describeGeom share this function; do not duplicate it.
     * N-S partition: x=xp, z in [rz0, rz1), joining the N and S walls.
     * E-W partition: z=zp, x in [rx0, rx1), joining the W and E walls.
     * Passage: partPassW blocks along the axis at y=32..35 in AIR (isNS=1 means along Z).
     * Low wall: continuous strip from the passage edge, at h=33/34 with air above.
     * Trim: continuous strip from the passage edge on WALL_MIN_Y only,
     * with vertical decorative wallpaper (AXIS=Y).
     */
    public static final class PartitionLayout {
        public final int[] nsX; // Sorted world X coordinates.
        public final int[] ewZ; // Sorted world Z coordinates.
        public final java.util.List<int[]> passes; // {isNS, fixed, from, to}, inclusive.
        public final java.util.List<int[]> lows; // {isNS, fixed, from, to, h}, inclusive.
        public final java.util.List<int[]> decors; // {isNS, fixed, from, to}, WALL_MIN_Y only.
        public final int rx0;
        public final int rz0;
        public final int rx1;
        public final int rz1; // Interior [rx0,rz0,rx1,rz1), exclusive ends.
        public PartitionLayout(int[] nsX, int[] ewZ, java.util.List<int[]> passes, java.util.List<int[]> lows,
                        java.util.List<int[]> decors, int rx0, int rz0, int rx1, int rz1) {
            this.nsX = nsX;
            this.ewZ = ewZ;
            this.passes = passes;
            this.lows = lows;
            this.decors = decors;
            this.rx0 = rx0;
            this.rz0 = rz0;
            this.rx1 = rx1;
            this.rz1 = rz1;
        }
    }

    /**
     * Plan partitions for room [rx0, rz0, rx1, rz1), with exclusive ends.
     * Null means no partitions: disabled, skipped by a roll, neither pair selected,
     * or not enough room. Probabilities and passage width come from cfg().
     * Up to two parallel walls per orientation; every segment must fit a partPassW passage.
     * Applying low walls still depends on the actual hasFullBacking result.
     */
    public static PartitionLayout computePartitions(long worldSeed, int ccx, int ccz, int phase,
                                             int rx0, int rz0, int rx1, int rz1) {
        if (!cfg().partitionsEnabled) {
            return null;
        }
        int w = rx1 - rx0;
        int d = rz1 - rz0;
        int passWidth = cfg().partPassW;
        if (w < 6 || d < 6) {
            return null; // Defensive check; in practice the minimum is 12.
        }
        float skip = RandomSource.create(mixSeed(worldSeed, ccx, ccz, 9000 + phase)).nextFloat();
        if (skip < cfg().partSkipP) {
            return null;
        }
        boolean wantNS = RandomSource.create(mixSeed(worldSeed, ccx, ccz, 9010 + phase)).nextFloat() < cfg().partPairP;
        boolean wantEW = RandomSource.create(mixSeed(worldSeed, ccx, ccz, 9011 + phase)).nextFloat() < cfg().partPairP;
        int nsCount = 0;
        int ewCount = 0;
        // The wall pair must be ≥18 long: width w for N-S partitions (the N/S walls),
        // depth d for E-W partitions. The second parallel partition splits the same pair.
        if (wantNS) {
            nsCount = 1;
            if (w >= 18 && RandomSource.create(mixSeed(worldSeed, ccx, ccz, 9012 + phase)).nextFloat() < cfg().partPairP) {
                nsCount = 2;
            }
        }
        if (wantEW) {
            ewCount = 1;
            if (d >= 18 && RandomSource.create(mixSeed(worldSeed, ccx, ccz, 9013 + phase)).nextFloat() < cfg().partPairP) {
                ewCount = 2;
            }
        }
        if (nsCount == 0 && ewCount == 0) {
            return null;
        }
        RandomSource rns = RandomSource.create(mixSeed(worldSeed, ccx * 5 + 1, ccz * 5 + 2, 9020 + phase));
        RandomSource rew = RandomSource.create(mixSeed(worldSeed, ccx * 5 + 3, ccz * 5 + 4, 9021 + phase));
        int[] nsX = new int[0];
        int[] ewZ = new int[0];
        // Up to 8 attempts; preserve roll order when checking passage width.
        for (int attempt = 0; attempt < 8; attempt++) {
            int[] candNS = pickParallel(rns, rx0 + 1, rx1 - 2, nsCount);
            int[] candEW = pickParallel(rew, rz0 + 1, rz1 - 2, ewCount);
            if (candNS == null || candEW == null) {
                continue;
            }
            if (segmentsOk(candNS, candEW, rx0, rz0, rx1, rz1, passWidth)) {
                nsX = candNS;
                ewZ = candEW;
                break;
            }
            if (attempt == 7) {
                // Prefer N-S, but a single orientation must still fit a passage.
                // If passW is too large, omit the walls.
                int[][] fallback = fallbackPartitions(candNS, candEW, rx0, rz0, rx1, rz1, passWidth);
                nsX = fallback[0];
                ewZ = fallback[1];
            }
        }
        if (nsX.length == 0 && ewZ.length == 0) {
            return null;
        }
        // Exactly one passage per segment between walls or intersections.
        RandomSource rpass = RandomSource.create(mixSeed(worldSeed, ccx * 7 + 5, ccz * 7 + 6, 9030 + phase));
        java.util.List<int[]> passes = new java.util.ArrayList<>();
        for (int xp : nsX) {
            int s = rz0;
            for (int zp : ewZ) {
                addPassage(passes, rpass, true, xp, s, zp - 1);
                s = zp + 1;
            }
            addPassage(passes, rpass, true, xp, s, rz1 - 1);
        }
        for (int zp : ewZ) {
            int s = rx0;
            for (int xp : nsX) {
                addPassage(passes, rpass, false, zp, s, xp - 1);
                s = xp + 1;
            }
            addPassage(passes, rpass, false, zp, s, rx1 - 1);
        }
        // Low walls: partLowP per passage side, equal odds of height 2 or 3,
        // length 1..remaining segment, contiguous from the edge and stopping at intersections.
        RandomSource rlow = RandomSource.create(mixSeed(worldSeed, ccx * 11 + 7, ccz * 11 + 9, 9040 + phase));
        java.util.List<int[]> lows = new java.util.ArrayList<>();
        for (int[] p : passes) {
            boolean isNS = p[0] == 1;
            int fixed = p[1];
            int from = p[2];
            int to = p[3];
            int segS;
            int segE;
            if (isNS) {
                segS = rz0;
                segE = rz1 - 1;
                for (int zp : ewZ) {
                    if (zp < from) {
                        segS = zp + 1;
                    } else if (zp > to) {
                        segE = zp - 1;
                        break;
                    }
                }
            } else {
                segS = rx0;
                segE = rx1 - 1;
                for (int xp : nsX) {
                    if (xp < from) {
                        segS = xp + 1;
                    } else if (xp > to) {
                        segE = xp - 1;
                        break;
                    }
                }
            }
            // N/W first, then S/E. If maxLen==1, keep the full wall height but consume
            // the same rolls so other low walls do not shift.
            // applyPartitions checks the actual backing later.
            if (rlow.nextFloat() < cfg().partLowP) {
                int h = rlow.nextFloat() < 0.5f ? WALL_MIN_Y + 1 : WALL_MIN_Y + 2;
                int maxLen = from - segS;
                if (maxLen > 0) {
                    int len = 1 + rlow.nextInt(maxLen);
                    if (maxLen != 1) {
                        lows.add(new int[]{isNS ? 1 : 0, fixed, from - len, from - 1, h});
                    }
                }
            }
            if (rlow.nextFloat() < cfg().partLowP) {
                int h = rlow.nextFloat() < 0.5f ? WALL_MIN_Y + 1 : WALL_MIN_Y + 2;
                int maxLen = segE - to;
                if (maxLen > 0) {
                    int len = 1 + rlow.nextInt(maxLen);
                    if (maxLen != 1) {
                        lows.add(new int[]{isNS ? 1 : 0, fixed, to + 1, to + len, h});
                    }
                }
            }
        }
        // Trim follows the same layout as low walls: from the passage edge to the
        // intersection, with chance partDecorP per side, on WALL_MIN_Y only.
        // Separate RNG stream (salt 9050) so low walls do not shift.
        RandomSource rdec = RandomSource.create(mixSeed(worldSeed, ccx * 13 + 11, ccz * 13 + 12, 9050 + phase));
        java.util.List<int[]> decors = new java.util.ArrayList<>();
        for (int[] p : passes) {
            boolean isNS = p[0] == 1;
            int fixed = p[1];
            int from = p[2];
            int to = p[3];
            int segS;
            int segE;
            if (isNS) {
                segS = rz0;
                segE = rz1 - 1;
                for (int zp : ewZ) {
                    if (zp < from) {
                        segS = zp + 1;
                    } else if (zp > to) {
                        segE = zp - 1;
                        break;
                    }
                }
            } else {
                segS = rx0;
                segE = rx1 - 1;
                for (int xp : nsX) {
                    if (xp < from) {
                        segS = xp + 1;
                    } else if (xp > to) {
                        segE = xp - 1;
                        break;
                    }
                }
            }
            if (rdec.nextFloat() < cfg().partDecorP) {
                int maxLen = from - segS;
                if (maxLen > 0) {
                    int len = 1 + rdec.nextInt(maxLen);
                    decors.add(new int[]{isNS ? 1 : 0, fixed, from - len, from - 1});
                }
            }
            if (rdec.nextFloat() < cfg().partDecorP) {
                int maxLen = segE - to;
                if (maxLen > 0) {
                    int len = 1 + rdec.nextInt(maxLen);
                    decors.add(new int[]{isNS ? 1 : 0, fixed, to + 1, to + len});
                }
            }
        }
        return new PartitionLayout(nsX, ewZ, passes, lows, decors, rx0, rz0, rx1, rz1);
    }

    /** Exactly one partPassW passage in inclusive segment [s, e]. */
    private static void addPassage(java.util.List<int[]> passes, RandomSource r,
                                   boolean isNS, int fixed, int s, int e) {
        int len = e - s + 1;
        if (len < cfg().partPassW) {
            return; // Defensive check; unreachable after segmentsOk.
        }
        int start = s + r.nextInt(len - cfg().partPassW + 1);
        passes.add(new int[]{isNS ? 1 : 0, fixed, start, start + cfg().partPassW - 1});
    }

    /** Parallel partition positions in inclusive [lo, hi], spaced at least 2 apart. */
    private static int[] pickParallel(RandomSource r, int lo, int hi, int count) {
        if (count <= 0) {
            return new int[0];
        }
        if (hi < lo) {
            return null;
        }
        if (count == 1) {
            return new int[]{lo + r.nextInt(hi - lo + 1)};
        }
        for (int t = 0; t < 8; t++) {
            int a = lo + r.nextInt(hi - lo + 1);
            int b = lo + r.nextInt(hi - lo + 1);
            if (Math.abs(a - b) >= 2) {
                return a < b ? new int[]{a, b} : new int[]{b, a};
            }
        }
        return null;
    }

    /**
     * Every wall segment must fit a passage. With one orientation, check the full
     * wall length. Does not consume RNG.
     */
    static boolean segmentsOk(int[] nsX, int[] ewZ, int rx0, int rz0, int rx1, int rz1,
                              int passWidth) {
        if (nsX.length > 0) {
            int s = rz0;
            for (int zp : ewZ) {
                if (zp - s < passWidth) {
                    return false;
                }
                s = zp + 1;
            }
            if (rz1 - s < passWidth) {
                return false;
            }
        }
        if (ewZ.length > 0) {
            int s = rx0;
            for (int xp : nsX) {
                if (xp - s < passWidth) {
                    return false;
                }
                s = xp + 1;
            }
            if (rx1 - s < passWidth) {
                return false;
            }
        }
        return true;
    }

    static int[][] fallbackPartitions(int[] nsX, int[] ewZ, int rx0, int rz0, int rx1, int rz1,
                                       int passWidth) {
        int[] empty = new int[0];
        if (nsX.length > 0 && segmentsOk(nsX, empty, rx0, rz0, rx1, rz1, passWidth)) {
            return new int[][]{nsX, empty};
        }
        if (ewZ.length > 0 && segmentsOk(empty, ewZ, rx0, rz0, rx1, rz1, passWidth)) {
            return new int[][]{empty, ewZ};
        }
        return new int[][]{empty, empty};
    }

    /**
     * Build full walls at y=32..35, carve AIR passages, lower walls to h with air above,
     * then add vertical wallpaper trim on WALL_MIN_Y only. Leave floors, ceilings, and lamps alone.
     * Trim cannot block passages: its strips are outside [from, to].
     * hasFullBacking prevents steps: a backed wall column stays full-height,
     * but the strip continues. setLocal clips writes to this chunk; backing depends on world state.
     */
    public static void applyPartitions(ChunkAccess chunk, int minX, int minZ, String style,
                                        PartitionLayout pl,
                                        java.util.function.Function<BlockPos, BlockState> view) {
        if (pl == null) {
            return;
        }
        BlockState wall = LevelPalettes.get(style).wall();
        BlockState air = Air();
        // 1. Full walls span the room and meet the outer walls.
        for (int xp : pl.nsX) {
            for (int wz = pl.rz0; wz <= pl.rz1 - 1; wz++) {
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    setLocal(chunk, minX, minZ, xp, wz, y, wall);
                }
            }
        }
        for (int zp : pl.ewZ) {
            for (int wx = pl.rx0; wx <= pl.rx1 - 1; wx++) {
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    setLocal(chunk, minX, minZ, wx, zp, y, wall);
                }
            }
        }
        // 2. partPassW×4 passages: air at full height.
        for (int[] p : pl.passes) {
            boolean isNS = p[0] == 1;
            int fixed = p[1];
            for (int a = p[2]; a <= p[3]; a++) {
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    if (isNS) {
                        setLocal(chunk, minX, minZ, fixed, a, y, air);
                    } else {
                        setLocal(chunk, minX, minZ, a, fixed, y, air);
                    }
                }
            }
        }
        // 3. Low walls: a continuous strip from the passage edge, with air above h=33/34.
        // Strips stay within their segments and never cross intersections.
        // Prevent steps by leaving columns full-height where they have solid backing.
        for (int[] l : pl.lows) {
            boolean isNS = l[0] == 1;
            int fixed = l[1];
            int h = l[4];
            boolean alongX = !isNS; // N-S walls run along Z; E-W walls along X.
            for (int a = l[2]; a <= l[3]; a++) {
                int wx = isNS ? fixed : a;
                int wz = isNS ? a : fixed;
                if (hasFullBacking(view, alongX, wx, wz)) {
                    continue; // Avoid a step: leave this column high and continue the strip.
                }
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    BlockState st = y <= h ? wall : air;
                    setLocal(chunk, minX, minZ, wx, wz, y, st);
                }
            }
        }
        // 4. Vertical trim (AXIS=Y) on WALL_MIN_Y only.
        // Strips stay outside passages and do not alter the tops of low walls.
        // WALL_MIN_Y..h remain wall blocks. Only partitions receive this trim.
        BlockState decor = LevelPalettes.swapForStyle(style, Blocks.YELLOW_WALLPAPER_DECORATIVE.get()
                .defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        for (int[] dc : pl.decors) {
            boolean isNS = dc[0] == 1;
            int fixed = dc[1];
            for (int a = dc[2]; a <= dc[3]; a++) {
                if (isNS) {
                    setLocal(chunk, minX, minZ, fixed, a, WALL_MIN_Y, decor);
                } else {
                    setLocal(chunk, minX, minZ, a, fixed, WALL_MIN_Y, decor);
                }
            }
        }
    }

    /**
     * Corridor doorway trim: low sections and first-layer trim on the outside
     * room wall on both sides of the opening, along the doorway plane.
     * Leave halls and merge doors untouched. Chances are cfg().neckLowP for low
     * sections and cfg().neckDecorP for trim. Rolls and lengths use coordinates,
     * but placement requires an intact wall in this chunk.
     * Flanks of length 1 stay full-height, like maxLen==1 for partitions.
     *
     * @param face fixed world coordinate of the wall face
     * @param openA openB bounds of the 3-block opening (inclusive world coordinates)
     * @param spanS spanE bounds of the wall face, equal to the room span (inclusive world coordinates)
     * @param faceAlongX true if the face runs along X (flanks vary in X), otherwise along Z
     */
    public static void dressDoorFlanks(ChunkAccess chunk, int minX, int minZ,
                                        BlockState wall, BlockState decor,
                                        int face, int openA, int openB,
                                        int spanS, int spanE, boolean faceAlongX,
                                        RandomSource rLow, RandomSource rDec,
                                        java.util.function.Function<BlockPos, BlockState> view) {
        // Flank 1 runs west/north from the opening; flank 2 runs east/south.
        dressFaceFlank(chunk, minX, minZ, wall, decor, face, openA - 1, -1, openA - spanS,
                faceAlongX, rLow, rDec, view);
        dressFaceFlank(chunk, minX, minZ, wall, decor, face, openB + 1, 1, spanE - openB,
                faceAlongX, rLow, rDec, view);
    }

    /** One flank extending out from the opening: random length 1..maxLen, ending at the wall edge.
     *  A separate check prevents steps (see hasFullBacking in lowerWallColumn). */
    private static void dressFaceFlank(ChunkAccess chunk, int minX, int minZ,
                                       BlockState wall, BlockState decor,
                                       int face, int startQ, int step, int maxLen,
                                       boolean faceAlongX,
                                       RandomSource rLow, RandomSource rDec,
                                       java.util.function.Function<BlockPos, BlockState> view) {
        if (maxLen < 1) {
            return; // The opening is at the corner: no flank, no rolls.
        }
        // Low sections: skip a one-block flank without rolling.
        if (maxLen > 1 && rLow.nextFloat() < cfg().neckLowP) {
            int len = 1 + rLow.nextInt(maxLen);
            int h = rLow.nextFloat() < 0.5f ? WALL_MIN_Y + 1 : WALL_MIN_Y + 2;
            for (int i = 0; i < len; i++) {
                int q = startQ + step * i;
                lowerWallColumn(chunk, minX, minZ, wall,
                        faceAlongX ? q : face, faceAlongX ? face : q, h, faceAlongX, view);
            }
        }
        // Trim: WALL_MIN_Y only; a single block is allowed as an accent.
        if (rDec.nextFloat() < cfg().neckDecorP) {
            int len = 1 + rDec.nextInt(maxLen);
            for (int i = 0; i < len; i++) {
                int q = startQ + step * i;
                decorWallFoot(chunk, minX, minZ, wall, decor,
                        faceAlongX ? q : face, faceAlongX ? face : q);
            }
        }
    }

    /**
     * Prevent steps: a low column needs clear backing on both faces across the wall
     * axis. Lowering a backed column would expose the solid wall behind it, so leave
     * that column full-height and continue the strip. Any column without air at
     * y=WALL_MIN..WALL_MAX counts as backing, regardless of block style.
     * Read world coordinates via the level's getBlockState because neighbors can
     * be in another chunk. Unreadable blocks count as solid as a fail-safe.
     * Consumes no RNG, but depends on block state and placement order; debug shows
     * the plan, not a guaranteed result.
     */
    private static boolean hasFullBacking(java.util.function.Function<BlockPos, BlockState> view,
                                          boolean alongX, int wx, int wz) {
        int bx0;
        int bz0;
        int bx1;
        int bz1;
        if (alongX) {
            bx0 = wx;
            bz0 = wz - 1;
            bx1 = wx;
            bz1 = wz + 1;
        } else {
            bx0 = wx - 1;
            bz0 = wz;
            bx1 = wx + 1;
            bz1 = wz;
        }
        return isFullColumn(view, bx0, bz0) || isFullColumn(view, bx1, bz1);
    }

    /** Is the column solid (no air at y=WALL_MIN..WALL_MAX)? Unreadable means true. */
    private static boolean isFullColumn(java.util.function.Function<BlockPos, BlockState> view,
                                        int wx, int wz) {
        try {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                if (view.apply(pos.set(wx, y, wz)).isAir()) {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            return true;
        }
    }

    /** Clear above h only if the wall column is intact and has no solid backing. */
    private static void lowerWallColumn(ChunkAccess chunk, int minX, int minZ,
                                        BlockState wall, int wx, int wz, int h, boolean alongX,
                                        java.util.function.Function<BlockPos, BlockState> view) {
        int lx = wx - minX;
        int lz = wz - minZ;
        if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
            return; // Let the owning chunk apply its own slice.
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
            if (!chunk.getBlockState(pos.set(lx, y, lz)).equals(wall)) {
                return; // Leave air, prefabs, and trim untouched.
            }
        }
        if (hasFullBacking(view, alongX, wx, wz)) {
            return; // Solid backing: keep the column full-height to avoid a step.
        }
        BlockState air = Air();
        for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
            setBlockSmart(chunk, pos.set(lx, y, lz), y <= h ? wall : air);
        }
    }

    /** Replace the base of a wall with decorative wallpaper at y=WALL_MIN only. */
    private static void decorWallFoot(ChunkAccess chunk, int minX, int minZ,
                                        BlockState wall, BlockState decor, int wx, int wz) {
        int lx = wx - minX;
        int lz = wz - minZ;
        if (lx < 0 || lx >= 16 || lz < 0 || lz >= 16) {
            return; // Let the owning chunk apply its own slice.
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        if (!chunk.getBlockState(pos.set(lx, WALL_MIN_Y, lz)).equals(wall)) {
            return; // Leave air, prefabs, and existing trim untouched.
        }
        setBlockSmart(chunk, pos.set(lx, WALL_MIN_Y, lz), decor);
    }

    private Level0Partitions() {
    }
}

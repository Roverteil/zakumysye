package com.example.backrooms.world.gen.level0;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.world.gen.LevelPalettes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;

import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;

/**
 * Low-level Level 0 chunk writes.
 * Base mass, air, and floor writes stay in their chunk; live writes require the server thread.
 */
public final class Level0BlockOps {
    private static final ThreadLocal<java.util.function.BiPredicate<Integer, Integer>> WRITE_LIMIT = new ThreadLocal<>();

    public static void limitWrites(java.util.function.BiPredicate<Integer, Integer> limit, Runnable action) {
        withWriteLimit(limit, () -> {
            action.run();
            return null;
        });
    }

    public static <T> T withWriteLimit(java.util.function.BiPredicate<Integer, Integer> limit,
                                       java.util.function.Supplier<T> action) {
        var previous = WRITE_LIMIT.get();
        WRITE_LIMIT.set(limit);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                WRITE_LIMIT.remove();
            } else {
                WRITE_LIMIT.set(previous);
            }
        }
    }

    static boolean permitsWrite(int x, int z) {
        var limit = WRITE_LIMIT.get();
        return (limit == null || limit.test(x, z)) && Level0PrefabSlices.permitsWrite(x, z);
    }
    /**
     * Dirty box for live recarve (inclusive world coordinates).
     * {@link #setBlockSmart} expands it between {@link #beginTracking} and
     * {@link #finishTracking}; resync and relighting use the box instead of the full chunk.
     * An empty box means there were no writes.
     */
    public static final class DirtyBox {
        public boolean dirty;
        public int minX = Integer.MAX_VALUE;
        public int minY = Integer.MAX_VALUE;
        public int minZ = Integer.MAX_VALUE;
        public int maxX = Integer.MIN_VALUE;
        public int maxY = Integer.MIN_VALUE;
        public int maxZ = Integer.MIN_VALUE;
    }

    private static final ThreadLocal<DirtyBox> TRACKER =
            ThreadLocal.withInitial(DirtyBox::new);
    private static final ThreadLocal<Boolean> TRACKING =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** Start tracking the dirty box for one recarved chunk. */
    public static void beginTracking() {
        DirtyBox b = TRACKER.get();
        b.dirty = false;
        b.minX = Integer.MAX_VALUE;
        b.minY = Integer.MAX_VALUE;
        b.minZ = Integer.MAX_VALUE;
        b.maxX = Integer.MIN_VALUE;
        b.maxY = Integer.MIN_VALUE;
        b.maxZ = Integer.MIN_VALUE;
        TRACKING.set(Boolean.TRUE);
    }

    /** Stop tracking; the returned box is valid until the next {@link #beginTracking}. */
    public static DirtyBox finishTracking() {
        TRACKING.set(Boolean.FALSE);
        return TRACKER.get();
    }

    private static void markDirty(int wx, int y, int wz) {
        if (!TRACKING.get()) {
            return;
        }
        DirtyBox b = TRACKER.get();
        b.dirty = true;
        if (wx < b.minX) {
            b.minX = wx;
        }
        if (wx > b.maxX) {
            b.maxX = wx;
        }
        if (y < b.minY) {
            b.minY = y;
        }
        if (y > b.maxY) {
            b.maxY = y;
        }
        if (wz < b.minZ) {
            b.minZ = wz;
        }
        if (wz > b.maxZ) {
            b.maxZ = wz;
        }
    }

    /** Skip unchanged writes only for a live {@link LevelChunk} with the flag enabled. */
    private static boolean skipSameEnabled(ChunkAccess chunk) {
        if (!(chunk instanceof LevelChunk)) {
            return false; // Generation (ProtoChunk) does not read to skip unchanged blocks.
        }
        try {
            return cfg().regenSkipSame;
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * Fill a world-space rectangle with base mass from the style palette
     * (floor, walls, ceiling, and reality failure). Shared by fillFromNoise
     * and regen reset: mass overwrites old phases before carving the current layout.
     * Use reality_failure_1 instead of bedrock at CAP_Y and UNDER_FLOOR_Y.
     * Generation fills everything; live recarve with {@code regen.splitMass}
     * can use only {@link #fillBasePlayable} (see resetAndRecarve).
     */
    public static void fillBase(ChunkAccess chunk, int minX, int minZ, String style,
                                int wx0, int wx1, int wz0, int wz1) {
        fillBaseDeep(chunk, minX, minZ, style, wx0, wx1, wz0, wz1);
        fillBasePlayable(chunk, minX, minZ, style, wx0, wx1, wz0, wz1);
    }

    /**
     * Deep mass at 0..30 (bottom cap, walls at 1..29, and the cap slab below the floor).
     * Shallow recarve skips it when no deep or hole prefabs are involved, preserving
     * player edits below the floor (see resetAndRecarve).
     */
    public static void fillBaseDeep(ChunkAccess chunk, int minX, int minZ, String style,
                                    int wx0, int wx1, int wz0, int wz1) {
        BlockState wall = LevelPalettes.get(style).wall();
        BlockState cap = Blocks.REALITY_FAILURE_1.get().defaultBlockState();

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int wx = Math.min(wx0, wx1); wx <= Math.max(wx0, wx1); wx++) {
            for (int wz = Math.min(wz0, wz1); wz <= Math.max(wz0, wz1); wz++) {
                int x = wx - minX;
                int z = wz - minZ;
                if (x < 0 || x >= 16 || z < 0 || z >= 16) {
                    continue; // Another chunk fills this part of the rectangle.
                }
                setBlockSmart(chunk, pos.set(x, BOTTOM_CAP_Y, z), cap);
                // Lower mass for deep prefabs: walls at 1..29.
                // Pits cut a shaft through it to the void (cutBottomShaft).
                for (int y = BOTTOM_CAP_Y + 1; y <= UNDER_FLOOR_Y - 1; y++) {
                    setBlockSmart(chunk, pos.set(x, y, z), wall);
                }
                setBlockSmart(chunk, pos.set(x, UNDER_FLOOR_Y, z), cap);
            }
        }
    }

    /**
     * Playable layer at 31..37 (floor, walls at 32..35, ceiling, cap).
     * Always filled for rooms, corridors, lamps, and clearing tall towers.
     */
    public static void fillBasePlayable(ChunkAccess chunk, int minX, int minZ, String style,
                                        int wx0, int wx1, int wz0, int wz1) {
        LevelPalettes.LevelPalette palette = LevelPalettes.get(style);
        BlockState floor = palette.floor();
        BlockState wall = palette.wall();
        BlockState ceiling = palette.ceiling();
        BlockState cap = Blocks.REALITY_FAILURE_1.get().defaultBlockState();

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int wx = Math.min(wx0, wx1); wx <= Math.max(wx0, wx1); wx++) {
            for (int wz = Math.min(wz0, wz1); wz <= Math.max(wz0, wz1); wz++) {
                int x = wx - minX;
                int z = wz - minZ;
                if (x < 0 || x >= 16 || z < 0 || z >= 16) {
                    continue; // Another chunk fills this part of the rectangle.
                }
                setBlockSmart(chunk, pos.set(x, FLOOR_Y, z), floor);
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    setBlockSmart(chunk, pos.set(x, y, z), wall);
                }
                setBlockSmart(chunk, pos.set(x, CEIL_Y, z), ceiling);
                setBlockSmart(chunk, pos.set(x, CAP_Y, z), cap);
            }
        }
    }

    /** Carve air at y=WALL_MIN..WALL_MAX, leaving the floor and lamps (merges keep room carpet). */
    public static void carveAir(ChunkAccess chunk, int minX, int minZ, int x0, int x1, int z0, int z1) {
        for (int wx = Math.min(x0, x1); wx <= Math.max(x0, x1); wx++) {
            for (int wz = Math.min(z0, z1); wz <= Math.max(z0, z1); wz++) {
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    setLocal(chunk, minX, minZ, wx, wz, y, Air());
                }
            }
        }
    }

    /**
     * Full-height corridor with connector flooring (pink with {@code lamps.pinkCarpet},
     * otherwise from the palette). Coordinates are in world space.
     */
    public static void carveBarX(ChunkAccess chunk, int minX, int minZ, String style,
                                  int x0, int x1, int z0, int z1) {
        BlockState floor = cfg().lampPinkCarpet ? pinkCarpet() : LevelPalettes.get(style).floor();
        for (int wx = Math.min(x0, x1); wx <= Math.max(x0, x1); wx++) {
            for (int wz = Math.min(z0, z1); wz <= Math.max(z0, z1); wz++) {
                for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
                    setLocal(chunk, minX, minZ, wx, wz, y, Air());
                }
                setLocal(chunk, minX, minZ, wx, wz, FLOOR_Y, floor);
            }
        }
    }

    /** Corridor along Z. */
    public static void carveBarZ(ChunkAccess chunk, int minX, int minZ, String style,
                                  int x0, int x1, int z0, int z1) {
        carveBarX(chunk, minX, minZ, style, x0, x1, z0, z1);
    }

    /** Optional pink connector carpet (lamps.pinkCarpet). */
    static BlockState pinkCarpet() {
        return Blocks.WET_CARPETS.get(net.minecraft.world.item.DyeColor.PINK.getId())
                .get().defaultBlockState();
    }

    /** Write at a world position inside this chunk only. Returns true if the block or BE changed. */
    public static boolean setLocal(ChunkAccess chunk, int minX, int minZ, int wx, int wz, int y, BlockState state) {
        int lx = wx - minX;
        int lz = wz - minZ;
        if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) {
            return setBlockSmart(chunk, new BlockPos(lx, y, lz), state);
        }
        return false;
    }

    /** Immutable world position from chunk-local X/Z and world Y. */
    static BlockPos worldPosition(ChunkPos chunkPos, BlockPos localPos) {
        return new BlockPos(chunkPos.getMinBlockX() + localPos.getX(), localPos.getY(),
                chunkPos.getMinBlockZ() + localPos.getZ());
    }

    /**
     * Write using local X/Z and world Y, removing an incompatible BE.
     * Pass ChunkAccess an immutable world position: the &amp;15 mask handles section
     * indices, but LevelChunk also passes the position to lighting, onRemove/onPlace,
     * and the BE constructor. The false flag sets isMoving=false; it does not disable side effects.
     *
     * <p>With regen.skipSame on a live chunk, skip unchanged blocks but still remove
     * incompatible BEs. Without skipSame, write and mark dirty even when unchanged.
     * The caller registers any fresh deterministic lamp BE.</p>
     */
    public static boolean setBlockSmart(ChunkAccess chunk, BlockPos pos, BlockState state) {
        BlockPos worldPos = worldPosition(chunk.getPos(), pos);
        if (!permitsWrite(worldPos.getX(), worldPos.getZ())) {
            return false;
        }
        BlockEntity be = chunk.getBlockEntity(worldPos);
        boolean removedEntity = be != null && !be.getType().isValid(state);
        if (removedEntity) {
            chunk.removeBlockEntity(worldPos);
            markDirty(worldPos.getX(), worldPos.getY(), worldPos.getZ());
        }
        if (skipSameEnabled(chunk) && chunk.getBlockState(worldPos).equals(state)) {
            return removedEntity;
        }
        chunk.setBlockState(worldPos, state, false);
        markDirty(worldPos.getX(), worldPos.getY(), worldPos.getZ());
        return true;
    }

    /**
     * Install a BE at a world position. LevelChunk needs ticker registration
     * via addAndRegisterBlockEntity; ProtoChunk registers it on load.
     */
    public static void setBlockEntityTicking(ChunkAccess chunk, BlockEntity be) {
        // The BE must belong to this chunk: a masked local check can accept a write
        // to another chunk. Reject it with a stack trace to identify the caller.
        net.minecraft.world.level.ChunkPos ccp = chunk.getPos();
        net.minecraft.core.BlockPos bp = be.getBlockPos();
        if (!permitsWrite(bp.getX(), bp.getZ())) {
            return;
        }
        if (bp.getX() < ccp.getMinBlockX() || bp.getX() > ccp.getMaxBlockX()
                || bp.getZ() < ccp.getMinBlockZ() || bp.getZ() > ccp.getMaxBlockZ()) {
            // Short stack trace to identify the caller passing out-of-chunk coordinates.
            StackTraceElement[] st = Thread.currentThread().getStackTrace();
            StringBuilder who = new StringBuilder();
            for (int i = 2; i < Math.min(8, st.length); i++) {
                if (who.length() > 0) {
                    who.append(" <- ");
                }
                String cn = st[i].getClassName();
                who.append(cn.substring(cn.lastIndexOf('.') + 1)).append('.')
                        .append(st[i].getMethodName()).append(':').append(st[i].getLineNumber());
                if (who.length() > 400) {
                    break;
                }
            }
            com.example.backrooms.world.level0.Level0Log.warn(
                    "BE-LEAK skipped: {} @ {} not in chunk {},{} via {}",
                    be.getType().toString(), bp.toShortString(), ccp.x, ccp.z, who);
            return;
        }
        if (chunk instanceof LevelChunk levelChunk) {
            levelChunk.addAndRegisterBlockEntity(be);
        } else {
            chunk.setBlockEntity(be);
        }
    }

    public static BlockState Air() {
        return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
    }

    private Level0BlockOps() {
    }
}

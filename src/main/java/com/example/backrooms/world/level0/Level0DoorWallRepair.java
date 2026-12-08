package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.Level0ChunkGenerator.DoorWallColumn;
import com.example.backrooms.world.gen.Level0ChunkGenerator.DoorWallPlan;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.example.backrooms.world.gen.level0.Level0BlockOps.Air;
import static com.example.backrooms.world.gen.level0.Level0BlockOps.setLocal;
import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MAX_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.WALL_MIN_Y;

public final class Level0DoorWallRepair {
    enum Evidence { READY, MISSING, BLOCKED }

    record Edit(DoorWallColumn column, boolean full, List<BlockPos> sides) {
    }

    static List<DoorWallColumn> changedBacking(DoorWallPlan before, DoorWallPlan after) {
        var oldLow = new HashSet<>(before.low());
        return after.backed().stream().filter(column -> {
            if (oldLow.contains(column)) return true;
            // The planned height can stay full even if the actual wall never caught up.
            var oldSupport = before.supports().get(column);
            return oldSupport != null && !oldSupport.equals(after.supports().get(column));
        }).toList();
    }

    static List<DoorWallColumn> newlyClear(DoorWallPlan before, DoorWallPlan after) {
        var oldBacked = new HashSet<>(before.backed());
        return after.low().stream().filter(oldBacked::contains).toList();
    }

    static boolean intersectsTop(DoorWallColumn column, AABB bounds) {
        return bounds.intersects(column.x(), column.lowHeight() + 1, column.z(),
                column.x() + 1, WALL_MAX_Y + 1, column.z() + 1);
    }

    static boolean matchesLowWall(ChunkAccess chunk, DoorWallColumn column, BlockState wall, BlockState trim) {
        return matchesProfile(chunk, column, wall, trim, column.lowHeight());
    }

    public static boolean matchesFullWall(ChunkAccess chunk, DoorWallColumn column, BlockState wall, BlockState trim) {
        return matchesProfile(chunk, column, wall, trim, WALL_MAX_Y);
    }

    private static boolean matchesProfile(ChunkAccess chunk, DoorWallColumn column, BlockState wall, BlockState trim,
                                          int top) {
        if (!Rect.chunk(chunk.getPos()).contains(column.x(), column.z())) return false;
        return matchesProfile(column, wall, trim, top, chunk::getBlockState, pos -> chunk.getBlockEntity(pos) != null);
    }

    static boolean matchesProfile(DoorWallColumn column, BlockState wall, BlockState trim,
                                  int top, Function<BlockPos, BlockState> states,
                                  java.util.function.Predicate<BlockPos> hasBlockEntity) {
        int x = column.x(), z = column.z(), h = column.lowHeight();
        if (h <= WALL_MIN_Y || h >= WALL_MAX_Y) return false;
        for (int y = WALL_MIN_Y; y <= WALL_MAX_Y; y++) {
            BlockPos pos = new BlockPos(x, y, z);
            if (hasBlockEntity.test(pos)) return false;
            BlockState expected = y <= top ? wall : Air();
            BlockState actual = states.apply(pos);
            if (!actual.equals(expected) && !(y == WALL_MIN_Y && actual.equals(trim))) return false;
        }
        return true;
    }

    static void restore(ChunkAccess chunk, DoorWallColumn column, BlockState wall, Consumer<BlockPos> changed) {
        writeTop(chunk, column, wall, changed);
    }

    static void lower(ChunkAccess chunk, DoorWallColumn column, Consumer<BlockPos> changed) {
        writeTop(chunk, column, Air(), changed);
    }

    private static void writeTop(ChunkAccess chunk, DoorWallColumn column, BlockState state,
                                 Consumer<BlockPos> changed) {
        var cp = chunk.getPos();
        for (int y = column.lowHeight() + 1; y <= WALL_MAX_Y; y++) {
            if (setLocal(chunk, cp.getMinBlockX(), cp.getMinBlockZ(), column.x(), column.z(), y, state)) {
                changed.accept(new BlockPos(column.x(), y, column.z()));
            }
        }
    }

    static Evidence evidence(Edit edit, Function<BlockPos, Boolean> fullInLoadedChunk) {
        if (edit.sides().isEmpty()) return Evidence.BLOCKED;
        boolean missing = false;
        for (BlockPos side : edit.sides()) {
            Boolean full = fullInLoadedChunk.apply(side);
            if (full == null) missing = true;
            else if (full) return edit.full() ? Evidence.READY : Evidence.BLOCKED;
        }
        return missing ? Evidence.MISSING : edit.full() ? Evidence.BLOCKED : Evidence.READY;
    }

    private Level0DoorWallRepair() {
    }
}

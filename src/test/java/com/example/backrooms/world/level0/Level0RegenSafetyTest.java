package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.GenerationTestSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.Map;
import java.util.function.Predicate;

public final class Level0RegenSafetyTest {
    public static void main(String[] args) {
        GenerationTestSupport.bootstrap();
        visibility();
        collision();
        escape();
    }

    private static void visibility() {
        var eye = new Vec3(.5, 33.5, .5);
        var target = new BlockPos(4, 33, 0);
        var end = new Vec3(4.5, 33.5, .5);
        var middle = new BlockPos(2, 33, 0);
        var wall = Blocks.STONE.defaultBlockState();
        var closed = new Grid(Map.of(middle, wall, target, wall));
        var open = new Grid(Map.of(target, wall));
        assert !Level0RegenSafety.clearSight(closed, eye, end, target, p -> true);
        assert Level0RegenSafety.clearSight(open, eye, end, target, p -> true)
                : "A changed solid surface is itself visible";
        assert Level0RegenSafety.clearSight(closed, eye, end, target, p -> !p.equals(middle))
                : "Unknown terrain cannot prove occlusion";
        var glass = new Grid(Map.of(middle, Blocks.GLASS.defaultBlockState()));
        assert Level0RegenSafety.clearSight(glass, eye, end, target, p -> true)
                : "A solid collision shape is not necessarily opaque";
        assert Level0RegenSafety.clearSightEither(eye, end, target, p -> p.equals(middle) ? 1 : 0)
                : "Removing a wall can expose the change";
        assert Level0RegenSafety.clearSightEither(eye, end, target, p -> p.equals(middle) ? 2 : 0)
                : "The change may be visible before the new wall occludes it";
        assert !Level0RegenSafety.clearSightEither(eye, end, target,
                p -> p.equals(middle) ? 1 : p.getX() == 3 ? 2 : 0)
                : "Each phase can occlude at a different point";
    }

    private static void collision() {
        var world = new Grid(Map.of());
        var body = new AABB(-.3, 32, .2, .3, 33.8, .8);
        var collision = CollisionContext.empty();
        var wall = Blocks.STONE.defaultBlockState();
        assert Level0RegenSafety.hits(world, collision, body, new BlockPos(-1, 33, 0), wall);
        assert Level0RegenSafety.hits(world, collision, body, new BlockPos(0, 33, 0), wall)
                : "Check the actual body crossing an X-block boundary";
        assert !Level0RegenSafety.hits(world, collision, body, new BlockPos(0, 31, 0), wall);
        assert !Level0RegenSafety.hits(world, collision, body, new BlockPos(0, 32, 0),
                Blocks.AIR.defaultBlockState());
    }

    private static void escape() {
        var start = new BlockPos(-16, 32, -16);
        var hall = walk(p -> p.getY() == 32 && p.getZ() == -16 && p.getX() >= -16, p -> true);
        var closed = walk(p -> hall.free(p) && p.getX() != -13, p -> true);
        var missingFloor = walk(hall::free, p -> p.getX() != -13);
        assert Level0RegenSafety.losesEscape(start, 6, 2, hall, closed);
        assert Level0RegenSafety.losesEscape(start, 6, 2, hall, missingFloor);
        assert !Level0RegenSafety.losesEscape(start, 6, 2, closed, closed)
                : "An already enclosed player does not lose a route here";
        var shortHall = walk(p -> hall.free(p) && p.getX() <= -12, p -> true);
        assert Level0RegenSafety.losesEscape(start, 6, 2, shortHall, closed)
                : "A short old escape route can still prevent a new pocket";
        var detour = walk(p -> hall.free(p) && p.getX() != -13
                || p.getY() == 32 && p.getZ() == -15 && p.getX() >= -16, p -> true);
        assert !Level0RegenSafety.losesEscape(start, 6, 2, hall, detour);
    }

    private static Level0RegenSafety.Walk walk(Predicate<BlockPos> free, Predicate<BlockPos> supported) {
        return new Level0RegenSafety.Walk() {
            public boolean free(BlockPos feet) { return free.test(feet); }
            public boolean supported(BlockPos feet) { return supported.test(feet); }
        };
    }

    private record Grid(Map<BlockPos, BlockState> states) implements BlockGetter {
        @Override public BlockState getBlockState(BlockPos pos) {
            return states.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return 64; }
        @Override public int getMinBuildHeight() { return 0; }
    }
}

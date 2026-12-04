package com.example.backrooms.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.util.RandomSource;

// RotatedPillarBlock handles orientation.
public class YellowWallpaperBlock extends RotatedPillarBlock {
    public YellowWallpaperBlock() {
        // As with carpets, define Properties in the constructor to avoid duplication.
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD)
                .strength(2.0f) // Same as wood.
                .sound(SoundType.WOOD)
                .randomTicks()); // Enable random ticks for this block.
    }

    @Override
    public boolean isFlammable(BlockState state, BlockGetter world, BlockPos pos, Direction face) {
        // This block can burn.
        return true;
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter world, BlockPos pos, Direction face) {
        // Higher flammability makes it easier for nearby fire to ignite the block.
        // Vanilla values:
        // - Planks: 20
        // - Wool: 60
        // - Leaves: 60
        // Use the same value as planks.
        return 20;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter world, BlockPos pos, Direction face) {
        // Higher fire spread speed makes fire spread faster from this block
        // to neighboring blocks. Vanilla values:
        // - Planks: 5
        // - Wool: 30
        // - Leaves: 30
        return 5;
    }

    @Override
    public void onPlace(BlockState state, Level world, BlockPos pos, BlockState oldState, boolean isMoving) {
        // Check for adjacent fire immediately on placement so wallpaper
        // placed next to an existing fire can ignite.
        super.onPlace(state, world, pos, oldState, isMoving);
        if (hasFireNearby(world, pos)) {
            scheduleFireTick(world, pos);
        }
    }

    @Override
    public void neighborChanged(BlockState state, Level world, BlockPos pos, Block block, BlockPos fromPos, boolean isMoving) {
        // Check for newly adjacent fire when a neighboring block changes.
        super.neighborChanged(state, world, pos, block, fromPos, isMoving);
        if (hasFireNearby(world, pos)) {
            scheduleFireTick(world, pos);
        }
    }

    // Scheduled tick.
    @Override
    public void tick(BlockState state, ServerLevel world, BlockPos pos, RandomSource random) {
        if (!hasFireNearby(world, pos)) {
            return;
        }

        if (random.nextFloat() < 0.5f) {
            world.setBlock(pos, Blocks.CHARRED_WALLPAPER.get().defaultBlockState()
                    .setValue(AXIS, state.getValue(AXIS)), 3);
        } else {
            world.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        }
    }


    // --- Private helpers ---

    private boolean hasFireNearby(Level world, BlockPos pos) {
        for (Direction direction : Direction.values()) {
            BlockState neighbor = world.getBlockState(pos.relative(direction));
            // Only open flames ignite wallpaper: fire and soul fire count, but lava does not.
            if (neighbor.is(net.minecraft.world.level.block.Blocks.FIRE)
                    || neighbor.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)) {
                return true;
            }
        }
        return false;
    }

    private void scheduleFireTick(Level world, BlockPos pos) {
        // Schedule tick() after 30 ticks (1.5 seconds) plus up to 10 random ticks
        // so the blocks do not all burn at once.
        if (!world.getBlockTicks().hasScheduledTick(pos, this)) {
            world.scheduleTick(pos, this, 30 + world.getRandom().nextInt(10));
        }
    }
}

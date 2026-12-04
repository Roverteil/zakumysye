package com.example.backrooms.block;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;

// Combining an axis with falling behavior has odd results: horizontal "beams"
// fall, and partial blocks can cause loss or duplication. If this gets in the way,
// use a regular stationary block instead of FallingBlock.
public class CharredWallpaperBlock extends FallingBlock {

    // Reuse the AXIS property from RotatedPillarBlock.
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;

    public CharredWallpaperBlock() {
        super(Properties.of()
                .mapColor(MapColor.WOOD)
                .strength(0.5f)
                .sound(SoundType.WOOD));
        // Set the default state for the axis.
        this.registerDefaultState(this.stateDefinition.any().setValue(AXIS, Direction.Axis.Y));
    }

    // --- Orientation logic from RotatedPillarBlock ---

    @Override
    public BlockState rotate(BlockState state, Rotation rot) {
        return RotatedPillarBlock.rotatePillar(state, rot);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(AXIS, context.getClickedFace().getAxis());
    }
}

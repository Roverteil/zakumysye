package com.example.backrooms.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;

public class BuzzingLampBlock extends AbstractLampBlock {

    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    public static final IntegerProperty BRIGHTNESS = IntegerProperty.create("brightness", 1, 4);

    public BuzzingLampBlock() {
        super(Properties.of()
                .mapColor(MapColor.METAL)
                .strength(3.0f)
                .lightLevel(state -> {
                    if (state.getValue(LIT)) {
                        return state.getValue(BRIGHTNESS) * 3; // 3, 6, 9, 12
                    } else {
                        return 0;
                    }
                }));
        this.registerDefaultState(this.stateDefinition.any().setValue(LIT, true).setValue(BRIGHTNESS, 4));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT, BRIGHTNESS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(LIT, !context.getLevel().hasNeighborSignal(context.getClickedPos()));
    }

    @Override
    public void neighborChanged(BlockState state, Level world, BlockPos pos, Block block, BlockPos fromPos, boolean isMoving) {
        if (!world.isClientSide()) {
            boolean isGettingPower = world.hasNeighborSignal(pos);

            // Power switches the lamp off.
            if (state.getValue(LIT) == isGettingPower) {
                world.setBlock(pos, state.cycle(LIT), 2);
            }
        }
        super.neighborChanged(state, world, pos, block, fromPos, isMoving);
    }
}

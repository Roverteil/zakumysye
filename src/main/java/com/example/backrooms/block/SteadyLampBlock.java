package com.example.backrooms.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.MapColor;

/**
 * Steady buzzing lamp that stays lit without flickering.
 * It shares the flickering lamp's on/off models; only the behavior differs.
 * The shared LampBlockEntity handles the hum, but this lamp never flickers.
 */
public class SteadyLampBlock extends AbstractLampBlock {

    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public SteadyLampBlock() {
        super(Properties.of()
                .mapColor(MapColor.METAL)
                .strength(3.0f)
                .lightLevel(state -> state.getValue(LIT) ? 12 : 0));
        this.registerDefaultState(this.stateDefinition.any().setValue(LIT, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(LIT, !context.getLevel().hasNeighborSignal(context.getClickedPos()));
    }

    @Override
    public void neighborChanged(BlockState state, Level world, BlockPos pos, Block block, BlockPos fromPos, boolean isMoving) {
        // Same inverted redstone logic as BuzzingLampBlock: on without a signal.
        if (!world.isClientSide()) {
            boolean isGettingPower = world.hasNeighborSignal(pos);
            if (state.getValue(LIT) == isGettingPower) {
                world.setBlock(pos, state.cycle(LIT), 2);
            }
        }
        super.neighborChanged(state, world, pos, block, fromPos, isMoving);
    }
}

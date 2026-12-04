package com.example.backrooms.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * Trap lamp: indistinguishable from a buzzing lamp (same LIT/BRIGHTNESS,
 * hum, and flicker), but it breaks when a player comes within 7 blocks
 * (see LampBlockEntity.tick). It deliberately extends BuzzingLampBlock:
 * the ticker distinguishes types with instanceof, while debug checks use is().
 * The explicit property override prevents changes to the parent from silently breaking this block.
 */
public class TrapLampBlock extends BuzzingLampBlock{
    public TrapLampBlock() {
        super();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        // Intentionally mirrors BuzzingLampBlock (LIT + BRIGHTNESS).
        builder.add(LIT, BRIGHTNESS);
    }
}

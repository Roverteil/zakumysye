package com.example.backrooms.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

public class WetCarpetBlock extends Block {

    public WetCarpetBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOL) // Use vanilla wool's map color.
                .strength(0.8f)
                .sound(SoundType.WOOL));
    }

    // --- Fire resistance ---

    @Override
    public boolean isFlammable(BlockState state, BlockGetter world, BlockPos pos, Direction face) {
        // The block cannot burn.
        return false;
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter world, BlockPos pos, Direction face) {
        // Zero flammability prevents fire from spreading to this block.
        return 0;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter world, BlockPos pos, Direction face) {
        // A spread speed of zero prevents fire from spreading from this block.
        return 0;
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter world, BlockPos pos) {
        ItemStack mainHandItem = player.getMainHandItem();

        // Only shears speed up breaking; hoes intentionally do not.
        if (mainHandItem.is(Items.SHEARS)) {
            return super.getDestroyProgress(state, player, world, pos) * 5.0F;
        }

        return super.getDestroyProgress(state, player, world, pos);
    }
}

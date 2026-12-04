package com.example.backrooms.block;

import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

/**
 * Reality anchor with beacon-like properties: hardness 3.0, glass, light
 * level 15, and requires the correct tool. Freezes chunks within RADIUS_CHUNKS.
 * Placeholder texture: assets/backrooms/textures/block/reality_anchor.png.
 */
public class RealityAnchorBlock extends BaseEntityBlock {
    /** Freeze radius in chunks, covering 3x3 chunks in total. */
    public static final int RADIUS_CHUNKS = 1;

    public RealityAnchorBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.DIAMOND)
                .strength(3.0F)
                .sound(SoundType.GLASS)
                .lightLevel(state -> 15)
                .requiresCorrectToolForDrops());
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RealityAnchorBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean isMoving) {
        super.onPlace(state, level, pos, oldState, isMoving);
        if (level instanceof ServerLevel serverLevel && !state.is(oldState.getBlock())) {
            Level0SaveData.get(serverLevel).addAnchor(pos, RADIUS_CHUNKS);
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        super.onRemove(state, level, pos, newState, isMoving);
        if (level instanceof ServerLevel serverLevel && !newState.is(this)) {
            Level0SaveData.get(serverLevel).removeAnchor(pos);
        }
    }
}

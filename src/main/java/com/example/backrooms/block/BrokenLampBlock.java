package com.example.backrooms.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

public class BrokenLampBlock extends AbstractLampBlock {
    public BrokenLampBlock() {
        super(Properties.of()
                .mapColor(MapColor.METAL)
                .strength(3.0f));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        // Broken lamps have no block entity, so they neither tick nor hum; healChunkEntities removes stale entities.
        // Inheriting LampBlockEntity used to leave a stale entity on BROKEN and trigger repeated restoration.
        return null;
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        // A broken lamp is inert and needs no ticker.
        return null;
    }
}

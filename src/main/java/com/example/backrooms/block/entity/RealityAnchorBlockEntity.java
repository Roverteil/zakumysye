package com.example.backrooms.block.entity;

import com.example.backrooms.block.RealityAnchorBlock;
import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class RealityAnchorBlockEntity extends BlockEntity {
    private int radiusChunks = RealityAnchorBlock.RADIUS_CHUNKS;
    private boolean loaded;

    public RealityAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.REALITY_ANCHOR.get(), pos, state);
    }

    public int getRadiusChunks() {
        return radiusChunks;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        loaded = true;
        registerAnchor();
    }

    @Override
    public void onChunkUnloaded() {
        loaded = false;
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        loaded = false;
        super.setRemoved();
    }

    private void registerAnchor() {
        if (level instanceof ServerLevel serverLevel && !isRemoved()
                && serverLevel.getBlockState(worldPosition).getBlock() instanceof RealityAnchorBlock) {
            Level0SaveData.get(serverLevel).addAnchor(worldPosition, radiusChunks);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag nbt) {
        nbt.putInt("RadiusChunks", this.radiusChunks);
        super.saveAdditional(nbt);
    }

    @Override
    public void load(CompoundTag nbt) {
        super.load(nbt);
        if (nbt.contains("RadiusChunks")) {
            this.radiusChunks = Level0SaveData.clampAnchorRadius(nbt.getInt("RadiusChunks"));
        }
        // /data merge calls load on an already loaded block entity without calling onLoad again.
        if (loaded) {
            registerAnchor();
        }
    }
}

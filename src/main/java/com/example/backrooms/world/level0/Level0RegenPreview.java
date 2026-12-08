package com.example.backrooms.world.level0;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Replays ordinary recarve against current blocks without running live chunk callbacks. */
final class Level0RegenPreview extends ProtoChunk {
    private final LevelChunk source;
    private final Predicate<BlockPos> nearBody;
    private final List<Level0RegenSafety.Placement> transientWrites;
    private final Map<BlockPos, BlockState> states = new LinkedHashMap<>();

    Level0RegenPreview(ServerLevel level, LevelChunk source, Predicate<BlockPos> nearBody,
                       List<Level0RegenSafety.Placement> transientWrites) {
        super(source.getPos(), UpgradeData.EMPTY, level,
                level.registryAccess().registryOrThrow(Registries.BIOME), null);
        this.source = source;
        this.nearBody = nearBody;
        this.transientWrites = transientWrites;
    }

    private BlockPos world(BlockPos p) {
        return new BlockPos(getPos().getMinBlockX() + (p.getX() & 15), p.getY(),
                getPos().getMinBlockZ() + (p.getZ() & 15));
    }

    @Override
    public BlockState getBlockState(BlockPos p) {
        BlockPos at = world(p);
        BlockState staged = states.get(at);
        return staged == null ? source.getBlockState(at) : staged;
    }

    @Override
    public BlockState setBlockState(BlockPos p, BlockState state, boolean moving) {
        BlockPos at = world(p);
        BlockState prior = states.get(at);
        if (prior == null) prior = source.getBlockState(at);
        if (!isOutsideBuildHeight(at.getY()) && !prior.equals(state)) {
            states.put(at, state);
            if (!state.isAir() && nearBody.test(at)) {
                transientWrites.add(new Level0RegenSafety.Placement(at, state));
            }
        }
        return prior;
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public void setBlockEntity(BlockEntity entity) {
    }

    @Override
    public void removeBlockEntity(BlockPos pos) {
    }

    void collect(Map<BlockPos, BlockState> result) {
        states.forEach((pos, after) -> {
            if (!source.getBlockState(pos).equals(after)) result.put(pos, after);
        });
    }
}

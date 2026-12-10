package com.example.backrooms.block.entity;

import com.example.backrooms.block.RealityAnchorBlock;
import com.example.backrooms.network.BBAnimationNetwork;
import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public class RealityAnchorBlockEntity extends BlockEntity {
    public static final String MECHANISM = "mechanism";
    public static final String CONTROLS = "controls";
    public static final String DEPLOY = "deploy";
    public static final String RETRACT = "retract";
    public static final String CONTROLS_TEST = "controls_test";
    public static final long NO_ANIMATION = Long.MIN_VALUE;
    private int radiusChunks = RealityAnchorBlock.RADIUS_CHUNKS;
    private boolean loaded;
    private Motion motion = new Motion(true, NO_ANIMATION);
    private long controlsStart = NO_ANIMATION;

    public RealityAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.REALITY_ANCHOR.get(), pos, state);
    }

    public int getRadiusChunks() {
        return radiusChunks;
    }

    public Motion motion() {
        return motion;
    }

    public long controlsStart() {
        return controlsStart;
    }

    public void playAction(String clip) {
        if (!(level instanceof ServerLevel server)) return;
        long start = server.getGameTime();
        if (!applyVisualAction(clip, start)) return;
        setChanged();
        server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 0);
        BBAnimationNetwork.triggerAnim(this, CONTROLS_TEST.equals(clip) ? CONTROLS : MECHANISM,
                clip, CONTROLS_TEST.equals(clip) ? 3 : 4);
    }

    public void acceptVisualTrigger(BBAnimationNetwork.Trigger trigger) {
        if (level == null || !level.isClientSide) return;
        String clip = trigger.clip();
        if (!(CONTROLS_TEST.equals(clip) ? CONTROLS : MECHANISM).equals(trigger.controller())) return;
        applyVisualAction(clip, trigger.startTick());
    }

    private boolean applyVisualAction(String clip, long start) {
        if (CONTROLS_TEST.equals(clip)) {
            if (start <= controlsStart) return false;
            controlsStart = start;
        } else if (DEPLOY.equals(clip) || RETRACT.equals(clip)) {
            Motion next = new Motion(DEPLOY.equals(clip), start);
            if (start < motion.startTick() || next.equals(motion)) return false;
            motion = next;
        } else {
            return false;
        }
        return true;
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(worldPosition).expandTowards(0, 1, 0).inflate(0.0625);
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
        nbt.putBoolean("Extended", motion.extended());
        if (motion.startTick() != NO_ANIMATION) nbt.putLong("MotionStart", motion.startTick());
        if (controlsStart != NO_ANIMATION) nbt.putLong("ControlsStart", controlsStart);
        super.saveAdditional(nbt);
    }

    @Override
    public void load(CompoundTag nbt) {
        super.load(nbt);
        if (nbt.contains("RadiusChunks")) {
            this.radiusChunks = Level0SaveData.clampAnchorRadius(nbt.getInt("RadiusChunks"));
        }
        motion = new Motion(!nbt.contains("Extended") || nbt.getBoolean("Extended"),
                nbt.contains("MotionStart") ? nbt.getLong("MotionStart") : NO_ANIMATION);
        controlsStart = nbt.contains("ControlsStart") ? nbt.getLong("ControlsStart") : NO_ANIMATION;
        // /data merge calls load on an already loaded block entity without calling onLoad again.
        if (loaded) {
            registerAnchor();
        }
    }

    public record Motion(boolean extended, long startTick) {}
}

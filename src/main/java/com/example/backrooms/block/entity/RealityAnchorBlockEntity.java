package com.example.backrooms.block.entity;

import com.example.backrooms.Sounds;
import com.example.backrooms.block.RealityAnchorBlock;
import com.example.backrooms.client.sound.RealityAnchorAudio;
import com.example.backrooms.menu.RealityAnchorMenu;
import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class RealityAnchorBlockEntity extends BlockEntity implements MenuProvider {
    public static final int ANCHOR = 0;
    public static final int LOCK = 1;
    public static final int STABILIZE = 2;
    public static final String DEPLOY = "deploy";
    public static final String RETRACT = "retract";
    public static final String CONTROLS_TEST = "controls_test";
    public static final long NO_ANIMATION = Long.MIN_VALUE;
    private static final int ANCHOR_BIT = 1 << ANCHOR;
    private static final int EXTRA_BITS = (1 << LOCK) | (1 << STABILIZE);
    private static final int TEST_COOLDOWN_TICKS = 40;
    private static final int SOUND_EVENT = 1;
    private static final int SWITCH_CLICK_OFF = 0;
    private static final int SWITCH_CLICK_ON = 1;
    private static final int POWER_FAILURE = 2;
    private final RealityAnchorInventory inventory = new RealityAnchorInventory(this::setChanged);
    private LazyOptional<IItemHandler> automation = LazyOptional.of(inventory::automation);
    private boolean reconcile = true;
    private int switches;
    private long motionStart = NO_ANIMATION;
    private long controlsStart = NO_ANIMATION;
    private long retractFromDeploy = NO_ANIMATION;
    private long retractFromTest = NO_ANIMATION;

    public RealityAnchorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.REALITY_ANCHOR.get(), pos, state);
    }

    public RealityAnchorInventory inventory() {
        return inventory;
    }

    public boolean isOn(int control) {
        return (switches & (1 << control)) != 0;
    }

    public long motionStart() {
        return motionStart;
    }

    public long controlsStart() {
        return controlsStart;
    }

    public long retractFromDeploy() {
        return retractFromDeploy;
    }

    public long retractFromTest() {
        return retractFromTest;
    }

    public boolean toggle(int control) {
        if (!(level instanceof ServerLevel server) || control < ANCHOR || control > STABILIZE) return false;
        if (control == ANCHOR) {
            boolean turningOff = isOn(ANCHOR);
            retractFromDeploy = turningOff ? motionStart : NO_ANIMATION;
            retractFromTest = turningOff ? controlsStart : NO_ANIMATION;
            switches = turningOff ? 0 : ANCHOR_BIT;
            motionStart = server.getGameTime();
            controlsStart = NO_ANIMATION;
            updateProtection(server);
            updateLight(server);
        } else {
            if (!isOn(ANCHOR)) return false;
            int next = switches ^ (1 << control);
            if (!isOn(control) && !inventory.canSupply(energyCost(next))) return false;
            switches = next;
            signalSound(server, isOn(control) ? SWITCH_CLICK_ON : SWITCH_CLICK_OFF);
        }
        setChanged();
        syncVisuals(server);
        return true;
    }

    private static int energyCost(int switches) {
        return Integer.bitCount(switches & EXTRA_BITS);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, RealityAnchorBlockEntity anchor) {
        ServerLevel server = (ServerLevel) level;
        if (anchor.reconcile) {
            anchor.reconcile = false;
            anchor.updateProtection(server);
            anchor.updateLight(server);
        }
        if (!anchor.inventory.tick(energyCost(anchor.switches))) {
            anchor.switches &= ANCHOR_BIT;
            anchor.setChanged();
            anchor.syncVisuals(server);
            anchor.signalSound(server, POWER_FAILURE);
        }
    }

    private void signalSound(ServerLevel server, int cue) {
        server.blockEvent(worldPosition, getBlockState().getBlock(), SOUND_EVENT, cue);
    }

    @Override
    public boolean triggerEvent(int id, int cue) {
        if (id != SOUND_EVENT || cue < SWITCH_CLICK_OFF || cue > POWER_FAILURE) return super.triggerEvent(id, cue);
        if (level != null && level.isClientSide) {
            var sound = switch (cue) {
                case SWITCH_CLICK_ON -> Sounds.ANCHOR_SWITCH_ON;
                case POWER_FAILURE -> Sounds.ANCHOR_POWER_FAILURE;
                default -> Sounds.ANCHOR_SWITCH_OFF;
            };
            RealityAnchorAudio.playCue(this, sound.get());
        }
        return true;
    }

    public void updateProtection(ServerLevel server) {
        Level0SaveData data = Level0SaveData.get(server);
        if (isOn(ANCHOR)) data.addAnchor(worldPosition, RealityAnchorBlock.RADIUS_CHUNKS);
        else data.removeAnchor(worldPosition);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && server.getServer().isSameThread()) {
            updateProtection(server);
        }
    }

    private void updateLight(ServerLevel server) {
        BlockState state = getBlockState();
        boolean on = isOn(ANCHOR);
        if (state.getValue(RealityAnchorBlock.LIT) != on) {
            server.setBlock(worldPosition, state.setValue(RealityAnchorBlock.LIT, on), Block.UPDATE_CLIENTS);
        }
    }

    public void playControlsTest() {
        if (level instanceof ServerLevel server) {
            long now = server.getGameTime();
            if (controlsStart == now) return;
            controlsStart = now;
            syncVisuals(server);
        }
    }

    public void signalPrevention() {
        if (isOn(ANCHOR) && (controlsStart == NO_ANIMATION
                || level.getGameTime() - controlsStart >= TEST_COOLDOWN_TICKS)) {
            playControlsTest();
        }
    }

    private void syncVisuals(ServerLevel server) {
        BlockState state = getBlockState();
        server.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.backrooms.reality_anchor");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new RealityAnchorMenu(id, playerInventory, this);
    }

    @Override
    public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (!isRemoved() && cap == ForgeCapabilities.ITEM_HANDLER) return automation.cast();
        return super.getCapability(cap, side);
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        automation.invalidate();
    }

    @Override
    public void reviveCaps() {
        super.reviveCaps();
        automation = LazyOptional.of(inventory::automation);
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveControls(tag);
        tag.putLong("ControlsStart", controlsStart);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this, ignored -> getUpdateTag());
    }

    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(worldPosition).expandTowards(0, 1, 0).inflate(0.0625);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        saveControls(tag);
        tag.put("Inventory", inventory.serializeNBT());
    }

    private void saveControls(CompoundTag tag) {
        tag.putInt("Switches", switches);
        tag.putLong("MotionStart", motionStart);
        if (retractFromDeploy != NO_ANIMATION) tag.putLong("RetractFromDeploy", retractFromDeploy);
        if (retractFromTest != NO_ANIMATION) tag.putLong("RetractFromTest", retractFromTest);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        switches = tag.getInt("Switches") & (ANCHOR_BIT | EXTRA_BITS);
        if (!isOn(ANCHOR)) switches = 0;
        motionStart = tag.contains("Switches", Tag.TAG_INT) ? tag.getLong("MotionStart") : NO_ANIMATION;
        controlsStart = tag.contains("ControlsStart", Tag.TAG_LONG) ? tag.getLong("ControlsStart") : NO_ANIMATION;
        retractFromDeploy = tag.contains("RetractFromDeploy", Tag.TAG_LONG) ? tag.getLong("RetractFromDeploy") : NO_ANIMATION;
        retractFromTest = tag.contains("RetractFromTest", Tag.TAG_LONG) ? tag.getLong("RetractFromTest") : NO_ANIMATION;
        if (tag.contains("Inventory", Tag.TAG_COMPOUND)) inventory.deserializeNBT(tag.getCompound("Inventory"));
        reconcile = true;
    }
}

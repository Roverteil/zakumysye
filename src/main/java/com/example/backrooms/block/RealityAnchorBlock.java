package com.example.backrooms.block;

import com.example.backrooms.Backrooms;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

/**
 * Reality anchor with beacon-like properties: hardness 3.0, glass, light
 * level 15, and requires the correct tool. Freezes chunks within RADIUS_CHUNKS.
 */
@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID)
public class RealityAnchorBlock extends BaseEntityBlock {
    /** Freeze radius in chunks, covering 3x3 chunks in total. */
    public static final int RADIUS_CHUNKS = 1;
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public RealityAnchorBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.DIAMOND)
                .strength(3.0F)
                .sound(SoundType.GLASS)
                .lightLevel(state -> 15)
                .noOcclusion()
                .requiresCorrectToolForDrops());
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RealityAnchorBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (level.getBlockEntity(pos) instanceof RealityAnchorBlockEntity anchor) {
            anchor.playAction(RealityAnchorBlockEntity.DEPLOY);
        }
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof RealityAnchorBlockEntity anchor)) return InteractionResult.PASS;
        if (!level.isClientSide) {
            anchor.playAction(player.isShiftKeyDown() ? RealityAnchorBlockEntity.CONTROLS_TEST
                    : anchor.motion().extended() ? RealityAnchorBlockEntity.RETRACT : RealityAnchorBlockEntity.DEPLOY);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @SubscribeEvent
    public static void allowControlsWithItemInHand(PlayerInteractEvent.RightClickBlock event) {
        if (event.getUseBlock() != Event.Result.DENY && event.getEntity().isShiftKeyDown()
                && event.getLevel().getBlockState(event.getPos()).getBlock() instanceof RealityAnchorBlock) {
            event.setUseBlock(Event.Result.ALLOW);
        }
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

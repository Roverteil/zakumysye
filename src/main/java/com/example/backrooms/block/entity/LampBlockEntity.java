package com.example.backrooms.block.entity;

import com.example.backrooms.Sounds;
import com.example.backrooms.block.Blocks;
import com.example.backrooms.block.BuzzingLampBlock;
import com.example.backrooms.block.SteadyLampBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public class LampBlockEntity extends BlockEntity {

    /** Hum audible range; no sound packet is sent to players beyond it. */
    public static final double SOUND_RADIUS = 16.0;

    private boolean canFlicker;
    private int flickerCooldown = 0;
    private int soundCooldown = 0;
    private int trapCheckCooldown = 0;

    public LampBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.LAMP_BLOCK_ENTITY.get(), pos, state);
        // The generator overrides this flag deterministically before setBlockEntity.
        if (state.getBlock() instanceof SteadyLampBlock) {
            this.canFlicker = false;
        } else if (state.is(Blocks.TRAP_LAMP.get())) {
            this.canFlicker = Math.random() < 0.5;
        } else {
            this.canFlicker = true;
        }
    }

    /** The generator sets this flag deterministically before calling chunk.setBlockEntity. */
    public void setCanFlicker(boolean canFlicker) {
        this.canFlicker = canFlicker;
    }

    /** Getters for {@code debug hum}, which finds hidden humming block entities. */
    public boolean isCanFlicker() {
        return canFlicker;
    }

    public int getSoundCooldown() {
        return soundCooldown;
    }

    public int getFlickerCooldown() {
        return flickerCooldown;
    }

    public int getTrapCheckCooldown() {
        return trapCheckCooldown;
    }

    /**
     * Offset the initial cooldowns using (seed, position) so lamps do not hum
     * or flicker in sync after chunk generation.
     */
    public void seedCooldowns(long worldSeed, int wx, int wz) {
        this.soundCooldown = Math.floorMod(hash(worldSeed, wx, wz, 1), 100);
        this.flickerCooldown = Math.floorMod(hash(worldSeed, wx, wz, 2), 80);
        this.trapCheckCooldown = Math.floorMod(hash(worldSeed, wx, wz, 3), 10);
    }

    private static int hash(long seed, int wx, int wz, int salt) {
        long h = seed + (long) wx * 341873128712L + (long) wz * 132897987541L + (long) salt * 1013904223L;
        h ^= h >>> 13;
        h *= 0x9E3779B97F4A7C15L;
        h ^= h >>> 29;
        return (int) (h ^ (h >>> 32));
    }

    @Override
    protected void saveAdditional(CompoundTag nbt) {
        nbt.putBoolean("CanFlicker", this.canFlicker);
        nbt.putInt("FlickerCooldown", this.flickerCooldown);
        nbt.putInt("SoundCooldown", this.soundCooldown);
        nbt.putInt("TrapCheckCooldown", this.trapCheckCooldown);
        super.saveAdditional(nbt);
    }

    @Override
    public void load(CompoundTag nbt) {
        super.load(nbt);
        if (nbt.contains("CanFlicker")) {
            this.canFlicker = nbt.getBoolean("CanFlicker");
        }
        if (nbt.contains("FlickerCooldown")) {
            this.flickerCooldown = nbt.getInt("FlickerCooldown");
        }
        if (nbt.contains("SoundCooldown")) {
            this.soundCooldown = nbt.getInt("SoundCooldown");
        }
        if (nbt.contains("TrapCheckCooldown")) {
            this.trapCheckCooldown = nbt.getInt("TrapCheckCooldown");
        }
    }

    public static void tick(Level level, BlockPos pos, BlockState state, LampBlockEntity blockEntity) {
        if (level.isClientSide()) return;

        boolean isSteady = state.getBlock() instanceof SteadyLampBlock;
        boolean isBuzz = state.getBlock() instanceof BuzzingLampBlock;
        if (!isSteady && !isBuzz) {
            return;
        }

        // A trap hums and flickers like a regular lamp; check for nearby players every 10 ticks.
        if (state.is(Blocks.TRAP_LAMP.get())) {
            if (blockEntity.trapCheckCooldown > 0) {
                blockEntity.trapCheckCooldown--;
            } else {
                blockEntity.trapCheckCooldown = 10;
                Player nearestPlayer = level.getNearestPlayer(pos.getX(), pos.getY(), pos.getZ(), 7.0, false);

                if (nearestPlayer != null) {
                    // Do not break the block again if it was replaced after we read its state.
                    if (!level.getBlockState(pos).is(Blocks.TRAP_LAMP.get())) {
                        return;
                    }
                    level.setBlock(pos, Blocks.BUZZING_LAMP_BROKEN.get().defaultBlockState(), 3);
                    // Remove any stale block entity; broken lamps must not have one.
                    level.removeBlockEntity(pos);
                    level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.0f, 0.5f);
                    return;
                }
            }
        }

        boolean lit = state.getValue(BlockStateProperties.LIT);
        if (lit) {
            // Play sound only if a player is in range; otherwise retry quietly.
            // Check the cooldown every tick, but scan for the nearest player only when it expires.
            if (blockEntity.soundCooldown > 0) {
                blockEntity.soundCooldown--;
            } else if (level.getNearestPlayer(pos.getX(), pos.getY(), pos.getZ(), SOUND_RADIUS, false) != null) {
                level.playSound(null, pos, Sounds.BUZZING_LAMP_AMBIENT.get(), SoundSource.BLOCKS, 1.0f, 1.0f);
                blockEntity.soundCooldown = 100; // Play the sound every 5 seconds.
            } else {
                blockEntity.soundCooldown = 20; // Nobody nearby; check again in one second.
            }

            // Only flickering lamps can flicker; canFlicker enables it for half of trap lamps.
            // Steady lamps never flicker because they are not BuzzingLampBlock instances.
            if (isBuzz && blockEntity.canFlicker) {
                if (blockEntity.flickerCooldown > 0) {
                    blockEntity.flickerCooldown--;
                } else {
                    // Read the state again in case the trap broke after the first read.
                    // Do not overwrite BROKEN with TRAP and undo the break.
                    BlockState cur = level.getBlockState(pos);
                    if (!cur.is(state.getBlock())) {
                        return;
                    }
                    RandomSource random = level.random;
                    int newBrightness = random.nextInt(4) + 1; // Random brightness from 1 to 4.
                    // Flag 2 notifies clients without neighbor updates; lighting updates on its own.
                    level.setBlock(pos, state.setValue(BuzzingLampBlock.BRIGHTNESS, newBrightness), 2);
                    blockEntity.flickerCooldown = random.nextInt(20, 100); // 1 to just under 5 seconds.
                }
            }
        }
    }
}

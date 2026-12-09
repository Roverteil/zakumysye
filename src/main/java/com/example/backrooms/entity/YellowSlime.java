package com.example.backrooms.entity;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.YellowSlimeSettings;
import com.example.backrooms.world.ModDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;

import javax.annotation.Nullable;

public final class YellowSlime extends Slime {
    private static final EntityDataAccessor<ItemStack> INSIDE_ITEM =
            SynchedEntityData.defineId(YellowSlime.class, EntityDataSerializers.ITEM_STACK);
    private static final String INSIDE_ITEM_TAG = "InsideItem";
    private static final ParticleOptions YELLOW_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.84F, 0.12F), 1.0F);

    private boolean insideItemInitialized;
    private boolean hasJoinedLevel;
    @Nullable
    private MobSpawnType initialSpawnType;

    public YellowSlime(EntityType<? extends YellowSlime> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        // Slime.remove creates children using this type without calling finalizeSpawn.
        entityData.define(INSIDE_ITEM, ItemStack.EMPTY);
    }

    public ItemStack getInsideItem() {
        return entityData.get(INSIDE_ITEM);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (!getInsideItem().isEmpty()) {
            tag.put(INSIDE_ITEM_TAG, getInsideItem().save(new CompoundTag()));
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(INSIDE_ITEM, tag.contains(INSIDE_ITEM_TAG, Tag.TAG_COMPOUND)
                ? ItemStack.of(tag.getCompound(INSIDE_ITEM_TAG)) : ItemStack.EMPTY);
        insideItemInitialized |= tag.contains(INSIDE_ITEM_TAG, Tag.TAG_COMPOUND);
    }

    @Nullable
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData data, @Nullable CompoundTag tag) {
        SpawnGroupData result = super.finalizeSpawn(level, difficulty, reason, data, tag);
        initialSpawnType = reason;
        if (YellowSlimeSettings.configured().permitsSpawn(reason)) {
            initializeInsideItem(level.getLevel().dimension());
        }
        return result;
    }

    private void initializeInsideItem(ResourceKey<Level> dimension) {
        if (!insideItemInitialized) {
            insideItemInitialized = true;
            entityData.set(INSIDE_ITEM, YellowSlimeSettings.configured().rollLoot(dimension, getRandom()));
        }
    }

    boolean allowJoin(ResourceKey<Level> dimension, boolean loadedFromDisk) {
        if (hasJoinedLevel || loadedFromDisk) {
            hasJoinedLevel = true;
            return true;
        }
        if (!YellowSlimeSettings.configured().permitsSpawn(initialSpawnType)) {
            return false;
        }
        // Explicit-NBT summons and direct insertions can skip finalizeSpawn.
        initializeInsideItem(dimension);
        hasJoinedLevel = true;
        return true;
    }

    @Override
    public void restoreFrom(Entity source) {
        super.restoreFrom(source);
        hasJoinedLevel = true; // Dimension transfer is not a new spawn.
    }

    public void markSplitOffspring() {
        insideItemInitialized = true;
        entityData.set(INSIDE_ITEM, ItemStack.EMPTY);
    }

    public void discardForRegeneration() {
        // Slime.remove can split an already dying slime even for DISCARDED.
        setRemoved(RemovalReason.DISCARDED);
        invalidateCaps();
        getBrain().clearMemories();
    }

    @Override
    protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {
        super.dropCustomDeathLoot(source, looting, recentlyHit);
        ItemStack inside = getInsideItem();
        if (!inside.isEmpty()) {
            entityData.set(INSIDE_ITEM, ItemStack.EMPTY);
            spawnAtLocation(inside);
        }
    }

    @Override
    protected ParticleOptions getParticleType() {
        return YELLOW_DUST;
    }

    static boolean canSpawn(EntityType<YellowSlime> type, ServerLevelAccessor level, MobSpawnType reason,
                            BlockPos pos, RandomSource random) {
        if (!BackroomsConfig.isModEnabled() || !ModDimensions.LEVEL0.equals(level.getLevel().dimension())
                || level.getDifficulty() == Difficulty.PEACEFUL || !YellowSlimeSettings.configured().permitsSpawn(reason)) {
            return false;
        }
        // The roof varies by prefab; the heightmap works even without skylight.
        if (pos.getY() >= level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ())) {
            return false;
        }
        BlockPos floor = pos.below();
        AABB volume = type.getAABB(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        return level.getBlockState(floor).isValidSpawn(level, floor, type)
                && level.noCollision(volume) && !level.containsAnyLiquid(volume)
                // Weight has no effect while the slime is the only natural monster entry.
                && (reason != MobSpawnType.NATURAL || YellowSlimeSettings.configured().passesSpawnRoll(random));
    }
}

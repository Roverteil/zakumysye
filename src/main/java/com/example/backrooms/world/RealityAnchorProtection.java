package com.example.backrooms.world;

import com.example.backrooms.Backrooms;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID)
public final class RealityAnchorProtection {
    private RealityAnchorProtection() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMobSpawn(MobSpawnEvent.PositionCheck event) {
        if (event.getLevel() instanceof ServerLevel level && isSpawnLocked(level, event.getEntity())) {
            event.setResult(Event.Result.DENY);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onFinalizeSpawn(MobSpawnEvent.FinalizeSpawn event) {
        if (event.getLevel() instanceof ServerLevel level && isSpawnLocked(level, event.getEntity())) {
            event.setSpawnCancelled(true);
            event.setCanceled(true);
        }
    }

    private static boolean isSpawnLocked(ServerLevel level, Mob mob) {
        if (!(mob instanceof Enemy) && mob.getType().getCategory() != MobCategory.MONSTER) return false;
        ChunkPos chunk = mob.chunkPosition();
        for (BlockPos pos : Level0SaveData.get(level).anchorsIntersecting(chunk.x, chunk.z, chunk.x, chunk.z)) {
            RealityAnchorBlockEntity anchor = getLoadedAnchor(level, pos);
            if (anchor != null && anchor.isOn(RealityAnchorBlockEntity.LOCK)) return true;
        }
        return false;
    }

    /** Hook for future events that can be prevented by STABILIZE. */
    public static boolean preventEvent(ServerLevel level, BlockPos eventPos) {
        ChunkPos chunk = new ChunkPos(eventPos);
        boolean prevented = false;
        for (BlockPos pos : Level0SaveData.get(level).anchorsIntersecting(chunk.x, chunk.z, chunk.x, chunk.z)) {
            RealityAnchorBlockEntity anchor = getLoadedAnchor(level, pos);
            if (anchor != null && anchor.isOn(RealityAnchorBlockEntity.STABILIZE)) {
                anchor.signalPrevention();
                prevented = true;
            }
        }
        return prevented;
    }

    public static void signalPreventedBump(ServerLevel level, Level0SaveData data,
                                           int minX, int minZ, int maxX, int maxZ) {
        for (BlockPos pos : data.anchorsIntersecting(minX, minZ, maxX, maxZ)) {
            RealityAnchorBlockEntity anchor = getLoadedAnchor(level, pos);
            if (anchor != null) anchor.signalPrevention();
        }
    }

    private static RealityAnchorBlockEntity getLoadedAnchor(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockEntity(pos) instanceof RealityAnchorBlockEntity anchor
                && !anchor.isRemoved() && anchor.isOn(RealityAnchorBlockEntity.ANCHOR) ? anchor : null;
    }
}

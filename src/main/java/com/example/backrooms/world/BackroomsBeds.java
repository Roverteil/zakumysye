package com.example.backrooms.world;

import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.entity.player.PlayerSetSpawnEvent;
import net.minecraftforge.event.entity.player.SleepingTimeCheckEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class BackroomsBeds {
    @SubscribeEvent
    public void allowRestAtAnyTime(SleepingTimeCheckEvent event) {
        if (ModDimensions.styleFor(event.getEntity().level().dimension()) != null) {
            event.setResult(Event.Result.ALLOW);
        }
    }

    @SubscribeEvent
    public void requireRealityAnchorForBedSpawn(PlayerSetSpawnEvent event) {
        BlockPos bed = event.getNewSpawn();
        if (!(event.getEntity() instanceof ServerPlayer player) || event.isForced() || bed == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (!event.getSpawnLevel().equals(level.dimension()) || ModDimensions.styleFor(level.dimension()) == null
                || !level.getBlockState(bed).isBed(level, bed, player)) {
            return;
        }
        // Vanilla passes the head of the bed, including when the player clicked the foot.
        if (!Level0SaveData.get(level).isChunkCoveredByRealityAnchor(new ChunkPos(bed).toLong())) {
            event.setCanceled(true);
            player.sendSystemMessage(Component.translatable("sleep.backrooms.no_safe_respawn"));
        }
    }
}

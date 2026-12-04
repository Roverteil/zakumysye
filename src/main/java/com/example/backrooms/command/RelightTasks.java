package com.example.backrooms.command;

import com.example.backrooms.Backrooms;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.IdentityHashMap;
import java.util.Map;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RelightTasks {
    static final int CHECKS_PER_TICK = 2048;
    static final int MAX_JOBS = 8;
    private static final Map<MinecraftServer, RelightWorkQueue<ResourceKey<Level>>> QUEUES = new IdentityHashMap<>();

    private RelightTasks() {
    }

    static boolean enqueue(ServerLevel level, BlockPos min, BlockPos max) {
        return QUEUES.computeIfAbsent(level.getServer(), server -> new RelightWorkQueue<>(MAX_JOBS))
                .enqueue(level.dimension(), min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        RelightWorkQueue<ResourceKey<Level>> queue = QUEUES.get(server);
        if (queue == null) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Skipping a position in an unloaded chunk still counts against the budget; do not load chunks.
        queue.drain(CHECKS_PER_TICK, (dimension, x, y, z) -> {
            ServerLevel level = server.getLevel(dimension);
            if (level != null && level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null) {
                level.getChunkSource().getLightEngine().checkBlock(pos.set(x, y, z));
            }
        });
        if (queue.size() == 0) {
            QUEUES.remove(server);
        }
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        reset(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        reset(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        reset(event.getServer());
    }

    private static void reset(MinecraftServer server) {
        var queue = QUEUES.remove(server);
        if (queue != null) {
            queue.clear();
        }
    }
}

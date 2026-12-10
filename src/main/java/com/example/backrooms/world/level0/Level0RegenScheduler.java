package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.level0.Level0Constants;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Periodically bumps the phase of rooms out of players' sight.
 *
 * <p>Every {@code regen.intervalTicks} ticks (default: 200, or 10 s), scan cells
 * in a spiral around players ({@code regen.radiusChunks}: code default 8, shipped
 * Level 0 default 3). Skip frozen (anchor or spawn) and player-occupied cells
 * via {@link Level0Instability#isFootprintFree}, then raycast from players' eyes
 * to room samples (center and optional corners at one or two heights). Bump rooms hidden
 * from all observers, up to {@code regen.maxRoomsPerCycle} (default: 3).
 * {@code bumpRoom} increments the phase and sets an exponential delay based on
 * {@code regen.lambda}. {@link Level0Instability#resetAndRecarve} recarves loaded
 * parts of the footprint in place; unloaded parts catch up later.</p>
 *
 * <p>A room is hidden only if every ray to every sample is blocked for every
 * observer. A single clear ray (e.g. through a door or corridor) rules out a bump.
 * A pristine cell (phase 0, no record) is due immediately: the scheduler, not
 * {@code handleLoad}, handles its first bump.</p>
 *
 * <p>Skip the tick when no observers are present. Spectators are not observers
 * and do not supply candidate centers. Cells with no loaded
 * chunks are skipped without raycasting; they catch up on load.</p>
 *
 * <p>Automatic planning may span ticks. Each tick shares a planning budget across
 * dimensions. The scheduler checks live eligibility again before a single commit.</p>
 *
 * <p>To restore legacy load-time bumps, set {@code regen.scheduler=false} and
 * {@code regen.loadBump=true}. Scheduling runs on the server thread
 * ({@code ServerTick}) and needs no additional synchronization.</p>
 */
public class Level0RegenScheduler {
    static final int PLANNING_STEPS_PER_TICK = 48;
    static final long PLANNING_NANOS_PER_TICK = 4_000_000;

    /** Last cycle's server tick per dimension; the first cycle is due immediately. */
    private final Map<ResourceKey<Level>, Long> lastRun = new HashMap<>();
    private final Map<ResourceKey<Level>, Cycle> cycles = new HashMap<>();
    private int firstDimension;

    private static final class Cycle {
        final ServerLevel level;
        final Level0RegenCandidates candidates = new Level0RegenCandidates();
        final RandomSource delayRandom = RandomSource.create();
        int bumped;
        long target;
        Level0Instability.PendingBump pending;

        Cycle(ServerLevel level, List<Player> watchers, int radius) {
            this.level = level;
            for (Player p : watchers) {
                candidates.addAround(playerCell(p.getBlockX()), playerCell(p.getBlockZ()), radius);
            }
        }
    }

    static final class PlanningBudget {
        private final long start;
        private int steps;

        PlanningBudget(long start) {
            this.start = start;
        }

        boolean take(long now) {
            // Let one step make progress even if tick setup used the time budget.
            if (steps >= PLANNING_STEPS_PER_TICK || (steps > 0 && now - start >= PLANNING_NANOS_PER_TICK)) {
                return false;
            }
            steps++;
            return true;
        }
    }

    /**
     * Ring buffer of the last 16 bumps ({@code dim cell=[x,z] old->new t=...}).
     * Read by {@code /backrooms debug regen} to confirm regeneration is running.
     * Shared because there may be more than one subscriber instance.
     */
    private static final java.util.ArrayDeque<String> RECENT_BUMPS = new java.util.ArrayDeque<>();
    private static final int RECENT_BUMPS_CAP = 16;

    private static synchronized void recordBump(ResourceKey<Level> dim, int ccx, int ccz,
                                                int oldPhase, int newPhase, long gameTime) {
        RECENT_BUMPS.addLast(dim.location() + " cell=[" + ccx + "," + ccz + "] "
                + oldPhase + "->" + newPhase + " t=" + gameTime);
        while (RECENT_BUMPS.size() > RECENT_BUMPS_CAP) {
            RECENT_BUMPS.removeFirst();
        }
    }

    /** Snapshot of the bump log for the debug command. */
    public static synchronized java.util.List<String> recentBumps() {
        return new java.util.ArrayList<>(RECENT_BUMPS);
    }

    /**
     * Force a cell bump ({@code /backrooms debug bump}): increment the phase,
     * set an exponential delay, recarve in place, and record the bump as usual.
     * Skip {@code nextEligible}, visibility, and player proximity checks, but not physical safety.
     * Spawn and write-set freeze checks still apply. Stale owner slices must
     * catch up first via the queue, with strict player protection.
     * Call on the server thread. Returns a message for chat.
     */
    public static Component forceBumpCell(ServerLevel level, int ccx, int ccz) {
        String style = ModDimensions.styleFor(level.dimension());
        if (style == null) {
            return Component.translatable("commands.backrooms.not_backrooms_dimension",
                    level.dimension().location().toString());
        }
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return Component.translatable("commands.backrooms.debug.bump.spawn", ccx, ccz);
        }
        com.example.backrooms.config.LevelConfig cfg =
                BackroomsConfig.levelForDimension(level.dimension());
        BackroomsConfig.bind(cfg);
        BackroomsConfig.bindManifest(BackroomsConfig.manifestForDimension(level.dimension()));
        try {
            Level0SaveData data = Level0SaveData.get(level);
            long seed = level.getSeed();
            String roomId = Level0Layout.roomId(ccx, ccz);
            int phase = data.getPhaseOrZero(roomId);
            if (Level0Instability.deferStaleOwners(level, data, ccx, ccz, phase)) {
                return Component.translatable("commands.backrooms.debug.bump.stale", ccx, ccz);
            }
            var change = Level0Instability.transition(level, data, seed, new Owner(ccx, ccz), phase);
            if (Level0Instability.isWriteSetFrozen(level, data, change)) {
                return Component.translatable("commands.backrooms.debug.bump.frozen", ccx, ccz);
            }
            long now = level.getGameTime();
            RandomSource delayRandom = RandomSource.create();
            if (!Level0Instability.tryBump(level, data, seed, style, change, now, delayRandom, false)) {
                return Component.translatable("commands.backrooms.debug.bump.write_blocked", ccx, ccz);
            }
            int newPhase = data.getPhaseOrZero(roomId);
            Level0Log.debug("regen force-bump: dim={} room={} {}->{}",
                    level.dimension().location(), roomId, phase, newPhase);
            recordBump(level.dimension(), ccx, ccz, phase, newPhase, now);
            return Component.translatable("commands.backrooms.debug.bump.success", roomId, phase, newPhase);
        } finally {
            BackroomsConfig.unbind();
        }
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        lastRun.clear();
        cycles.clear();
        firstDimension = 0;
        synchronized (Level0RegenScheduler.class) {
            RECENT_BUMPS.clear();
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server == null || !server.isRunning()) {
            return;
        }
        if (!BackroomsConfig.isModEnabled()) {
            cycles.clear();
            return;
        }
        long tick = server.getTickCount();
        var dims = List.copyOf(ModDimensions.ALIASES.values());
        var budget = new PlanningBudget(System.nanoTime());
        int start = firstDimension;
        firstDimension = (firstDimension + 1) % dims.size();
        for (int i = 0; i < dims.size(); i++) {
            if (runDimension(server, dims.get((start + i) % dims.size()), tick, budget)) break;
        }
    }

    private boolean runDimension(MinecraftServer server, ResourceKey<Level> dim, long tick, PlanningBudget budget) {
        ServerLevel level = server.getLevel(dim);
        String style = ModDimensions.styleFor(dim);
        if (level == null || style == null) {
            cycles.remove(dim);
            return false;
        }
        LevelConfig cfg = BackroomsConfig.levelForDimension(level.dimension());
        if (!cfg.regenScheduler) {
            cycles.remove(dim);
            return false;
        }
        List<Player> watchers = new ArrayList<>();
        for (Player p : level.players()) {
            if (!p.isSpectator()) {
                watchers.add(p);
            }
        }
        if (watchers.isEmpty()) {
            cycles.remove(dim);
            return false;
        }
        int radiusCells = (cfg.regenRadiusChunks * 16 + Level0Constants.CELL - 1) / Level0Constants.CELL;
        var cycle = cycles.get(dim);
        if (cycle == null || cycle.level != level) {
            long last = lastRun.getOrDefault(dim, tick - cfg.regenIntervalTicks);
            if (cycle == null && tick - last < cfg.regenIntervalTicks) return false;
            lastRun.put(dim, tick);
            cycle = new Cycle(level, watchers, radiusCells);
            cycles.put(dim, cycle);
        }

        Level0SaveData data = Level0SaveData.get(level);
        long now = level.getGameTime();
        long seed = level.getSeed();
        BackroomsConfig.bind(cfg);
        BackroomsConfig.bindManifest(BackroomsConfig.manifestForDimension(level.dimension()));
        try {
            if (cycle.pending != null) {
                int ccx = (int) (cycle.target >> 32), ccz = (int) cycle.target;
                if (!cycle.pending.isCurrent(data) || !withinRadius(watchers, radiusCells, ccx, ccz)
                        || !isCellLoaded(level, ccx, ccz)) {
                    cycle.pending = null;
                }
            }
            while (cycle.bumped < cfg.regenMaxRoomsPerCycle) {
                var pending = cycle.pending;
                if (pending == null && !cycle.candidates.hasNext()) break;
                if (!budget.take(System.nanoTime())) return false;
                if (pending == null) {
                    Long candidate = cycle.candidates.next();
                    if (candidate == null) continue;
                    long key = candidate;
                    int ccx = (int) (key >> 32), ccz = (int) key;
                    int phase = data.getPhaseOrZero(Level0Layout.roomId(ccx, ccz));
                    if (eligibleCell(level, data, watchers, now, radiusCells, ccx, ccz, phase)) {
                        var change = Level0Instability.transition(level, data, seed, new Owner(ccx, ccz), phase);
                        if (eligibleRoom(level, data, watchers, cfg, seed, change)) {
                            cycle.target = key;
                            cycle.pending = Level0Instability.beginBump(level, data, seed, style, change);
                        }
                    }
                } else if (!pending.planner.complete()) {
                    pending.planner.step();
                } else {
                    cycle.pending = null;
                    int ccx = (int) (cycle.target >> 32), ccz = (int) cycle.target;
                    int oldPhase = pending.oldPhase();
                    if (eligibleCell(level, data, watchers, now, radiusCells, ccx, ccz, oldPhase)
                            && eligibleRoom(level, data, watchers, cfg, seed, pending.change())
                            && Level0Instability.finishBump(level, data, seed, style, pending, now, cycle.delayRandom)) {
                        cycle.bumped++;
                        String roomId = Level0Layout.roomId(ccx, ccz);
                        int newPhase = data.getPhaseOrZero(roomId);
                        Level0Log.debug("regen bump: dim={} room={} {}->{}", dim.location(), roomId, oldPhase, newPhase);
                        recordBump(dim, ccx, ccz, oldPhase, newPhase, now);
                        if (cycle.bumped >= cfg.regenMaxRoomsPerCycle) cycles.remove(dim);
                        return true;
                    }
                }
            }
            cycles.remove(dim);
            return false;
        } finally {
            BackroomsConfig.unbind();
        }
    }

    private static int playerCell(int block) {
        return Math.floorDiv(block, Level0Constants.CELL);
    }

    private static boolean withinRadius(List<Player> watchers, int radius, int ccx, int ccz) {
        for (Player p : watchers) {
            if (Math.abs(ccx - playerCell(p.getBlockX())) <= radius
                    && Math.abs(ccz - playerCell(p.getBlockZ())) <= radius) return true;
        }
        return false;
    }

    private static boolean eligibleCell(ServerLevel level, Level0SaveData data, List<Player> watchers,
                                         long now, int radius, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz) || !withinRadius(watchers, radius, ccx, ccz)) return false;
        if (Level0Instability.deferStaleOwners(level, data, ccx, ccz, phase)) return false;
        var state = data.peekRoom(Level0Layout.roomId(ccx, ccz));
        return (state == null || now >= state.nextEligible) && isCellLoaded(level, ccx, ccz);
    }

    private static boolean eligibleRoom(ServerLevel level, Level0SaveData data, List<Player> watchers,
                                         LevelConfig cfg, long seed, Level0Instability.Transition change) {
        int[] room = change.currentRoom(seed);
        return Level0Instability.isFootprintFree(level, data, change, room)
                && !isRoomVisible(level, watchers, room, cfg);
    }

    /** At least one chunk in the cell is a loaded LevelChunk; otherwise there is nothing to recarve. */
    private static boolean isCellLoaded(ServerLevel level, int ccx, int ccz) {
        for (long c : Level0Layout.chunksForCell(ccx, ccz)) {
            ChunkAccess access = level.getChunk(ChunkPos.getX(c), ChunkPos.getZ(c),
                    ChunkStatus.FULL, false);
            if (access instanceof LevelChunk) {
                return true;
            }
        }
        return false;
    }

    /**
     * A room is visible if any ray from an observer's eye to a sample is clear
     * (MISS). Sample the center and optionally four corners inset by two blocks,
     * at one or two heights (low and high). Only loaded blocks can occlude it.
     */
    private static boolean isRoomVisible(ServerLevel level, List<Player> watchers, int[] r, LevelConfig cfg) {
        List<int[]> samples = new ArrayList<>(5);
        int cx = (r[0] + r[2]) / 2;
        int cz = (r[1] + r[3]) / 2;
        samples.add(new int[]{cx, cz});
        if (cfg.regenSightCorners) {
            // A two-block inset keeps corners inside rooms at least 12 blocks
            // wide with either end convention. Sample only the center if under 5.
            int ax0 = r[0] + 2;
            int ax1 = r[2] - 2;
            int az0 = r[1] + 2;
            int az1 = r[3] - 2;
            if (ax1 >= ax0 && az1 >= az0
                    && (ax0 != cx || az0 != cz) && (ax1 != cx || az0 != cz)
                    && (ax0 != cx || az1 != cz) && (ax1 != cx || az1 != cz)) {
                samples.add(new int[]{ax0, az0});
                samples.add(new int[]{ax1, az0});
                samples.add(new int[]{ax0, az1});
                samples.add(new int[]{ax1, az1});
            }
        }
        int lowY = Level0Constants.WALL_MIN_Y + 1;
        int highY = Level0Constants.WALL_MAX_Y;
        int levels = Math.max(1, Math.min(2, cfg.regenSightLevels));
        var safety = new Level0RegenSafety(level, true);
        for (Player player : watchers) {
            Vec3 eye = player.getEyePosition();
            for (int[] s : samples) {
                for (int l = 0; l < levels; l++) {
                    int y = l == 0 ? lowY : highY;
                    Vec3 end = new Vec3(s[0] + 0.5, y, s[1] + 0.5);
                    if (safety.visibleRoomSample(player, eye, end)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}

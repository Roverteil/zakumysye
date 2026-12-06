package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.level0.Level0CellMath;
import com.example.backrooms.world.gen.level0.Level0Constants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
 * <p>Skip the tick when no observers are present. Spectators do not count, so
 * an AFK spectator cannot attract or block regeneration. Cells with no loaded
 * chunks are skipped without raycasting; they catch up on load.</p>
 *
 * <p>To restore legacy load-time bumps, set {@code regen.scheduler=false} and
 * {@code regen.loadBump=true}. Scheduling runs on the server thread
 * ({@code ServerTick}) and needs no additional synchronization.</p>
 */
public class Level0RegenScheduler {
    /** Last cycle's server tick per dimension; the first cycle is due immediately. */
    private final Map<ResourceKey<Level>, Long> lastRun = new HashMap<>();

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
     * Skip {@code nextEligible}, visibility, and player proximity checks.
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
            if (Level0Instability.isWriteSetFrozen(level, data, seed, ccx, ccz, phase)) {
                return Component.translatable("commands.backrooms.debug.bump.frozen", ccx, ccz);
            }
            long now = level.getGameTime();
            RandomSource delayRandom = RandomSource.create();
            if (!Level0Instability.tryBump(level, data, seed, style, ccx, ccz, phase, now, delayRandom)) {
                return Component.translatable("commands.backrooms.debug.bump.door_blocked", ccx, ccz);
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
            return;
        }
        long tick = server.getTickCount();
        for (ResourceKey<Level> dim : ModDimensions.ALIASES.values()) {
            runDimension(server, dim, tick);
        }
    }

    private void runDimension(MinecraftServer server, ResourceKey<Level> dim, long tick) {
        ServerLevel level = server.getLevel(dim);
        if (level == null) {
            return;
        }
        if (ModDimensions.styleFor(level.dimension()) == null) {
            return; // not a managed dimension
        }
        LevelConfig cfg = BackroomsConfig.levelForDimension(level.dimension());
        if (!cfg.regenScheduler) {
            return;
        }
        List<Player> watchers = new ArrayList<>();
        for (Player p : level.players()) {
            if (!p.isSpectator()) {
                watchers.add(p);
            }
        }
        if (watchers.isEmpty()) {
            return; // leave lastRun unchanged so a cycle can run soon after a player enters
        }
        long last = lastRun.getOrDefault(dim, tick - cfg.regenIntervalTicks);
        if (tick - last < cfg.regenIntervalTicks) {
            return;
        }
        lastRun.put(dim, tick);

        Level0SaveData data = Level0SaveData.get(level);
        long now = level.getGameTime();
        long seed = level.getSeed();
        String style = ModDimensions.styleFor(level.dimension());
        RandomSource delayRandom = RandomSource.create();

        // Bind the config so roomRectOf and prefabFootprintOf do not fall back
        // to defaults. handleLoad and resetAndRecarve need the same binding.
        BackroomsConfig.bind(cfg);
        BackroomsConfig.bindManifest(BackroomsConfig.manifestForDimension(level.dimension()));
        try {
            int radiusCells = (cfg.regenRadiusChunks * 16 + Level0Constants.CELL - 1)
                    / Level0Constants.CELL;
            Set<Long> ordered = new LinkedHashSet<>();
            for (Player p : watchers) {
                int pcx = Math.floorDiv(p.getBlockX(), Level0Constants.CELL);
                int pcz = Math.floorDiv(p.getBlockZ(), Level0Constants.CELL);
                Level0RegenCandidates.addAround(ordered, pcx, pcz, radiusCells);
            }

            int scanned = 0;
            int bumped = 0;
            for (long key : ordered) {
                if (bumped >= cfg.regenMaxRoomsPerCycle) {
                    break; // cycle budget exhausted; leave the rest for the next cycle
                }
                int ccx = (int) (key >> 32);
                int ccz = (int) key;
                if (Level0Layout.isSpawnCell(ccx, ccz)) {
                    continue; // spawn is always stable
                }
                String roomId = Level0Layout.roomId(ccx, ccz);
                Level0SaveData.RoomState rs = data.peekRoom(roomId); // read-only; does not grow the save
                int phase = rs != null ? rs.phase : 0;
                // Repair stale loaded owners before considering any new phase,
                // even while nextEligible is in the future. Retry has its own
                // bounded budget and strict player/anchor guards.
                if (Level0Instability.deferStaleOwners(level, data, ccx, ccz, phase)) {
                    continue;
                }
                if (rs != null && now < rs.nextEligible) {
                    continue; // exponential delay from regen.lambda has not elapsed
                }
                if (!isCellLoaded(level, ccx, ccz)) {
                    continue; // nothing to recarve now; unloaded slices catch up on load
                }
                scanned++;
                if (!Level0Instability.isFootprintFree(level, ccx, ccz, data, seed, phase)) {
                    continue; // anchor or spawn protection, or a player too close
                }
                if (isRoomVisible(level, watchers, seed, ccx, ccz, phase, cfg)) {
                    continue; // at least one observer has a clear line of sight
                }
                int oldPhase = phase;
                if (!Level0Instability.tryBump(level, data, seed, style, ccx, ccz, oldPhase, now, delayRandom)) {
                    continue;
                }
                int newPhase = data.getPhaseOrZero(roomId);
                bumped++;
                // Enable debugLogging for per-bump diagnostics.
                Level0Log.debug("regen bump: dim={} room={} {}->{}",
                        dim.location(), roomId, oldPhase, newPhase);
                recordBump(dim, ccx, ccz, oldPhase, newPhase, now);
            }
            if (scanned > 0 || bumped > 0) {
                Level0Log.debug("regen scheduler: dim={} candidates={} scanned={} bumped={}",
                        dim.location(), ordered.size(), scanned, bumped);
            }
        } finally {
            BackroomsConfig.unbind();
        }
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
     * at one or two heights (low and high). A BLOCK hit counts as blocked even
     * right at the sample (e.g. a partition or decor covers it).
     */
    private static boolean isRoomVisible(ServerLevel level, List<Player> watchers,
                                         long seed, int ccx, int ccz, int phase, LevelConfig cfg) {
        int[] r = Level0CellMath.roomRectOf(seed, ccx, ccz, phase);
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
        for (Player player : watchers) {
            Vec3 eye = player.getEyePosition();
            for (int[] s : samples) {
                for (int l = 0; l < levels; l++) {
                    int y = l == 0 ? lowY : highY;
                    Vec3 end = new Vec3(s[0] + 0.5, y, s[1] + 0.5);
                    BlockHitResult hit = level.clip(new ClipContext(eye, end,
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                    if (hit.getType() == HitResult.Type.MISS) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}

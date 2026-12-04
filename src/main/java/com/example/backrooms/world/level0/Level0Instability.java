package com.example.backrooms.world.level0;

import com.example.backrooms.block.RealityAnchorBlock;
import com.example.backrooms.block.entity.LampBlockEntity;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.level0.Level0BlockOps;
import com.example.backrooms.world.gen.level0.Level0CellMath;
import com.example.backrooms.world.gen.level0.Level0Constants;
import com.example.backrooms.world.gen.level0.Level0Prefabs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.TickTask;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Level 0 instability regenerates rooms out of players' sight.
 * {@link Level0RegenScheduler} handles scheduled phase bumps. On chunk load,
 * recarve stale slices while protecting anchors and nearby players.
 * {@code regen.loadBump} enables legacy load-time bumps (default: false).
 * A reset covers the old and new footprints, but does not track dependencies
 * between neighboring connector or column halves. A partial recarve does not
 * bring those halves up to date.
 *
 * Threading (prevents dark patches): {@code ChunkEvent.Load} can fire on
 * a worldgen worker, but live chunk edits ({@code setBlockState}, {@code setUnsaved},
 * {@code setDirty}, and lighting updates) are safe only on the server thread.
 * The event just queues {@code handleLoad}, which looks up the chunk by position
 * and exits if it unloaded in the meantime.
 */
public class Level0Instability {
    // Read resetMargin, playerNear, reset, and resync from the level's regen.*
    // config through BackroomsConfig.levelForDimension.
    // Proposed bump: legacy centre+prefab distance and current room occupancy.
    // Catch-up: stricter player distance to the whole-chunk old/new write-set.

    private record Relight(ServerLevel level, java.util.List<Long> chunks, int yBot, int yTop) {
    }

    // Used only by server-thread regen and the END tick handler below.
    private static final Level0RelightQueue<Relight> RELIGHTS = new Level0RelightQueue<>();

    private record Catchup(ServerLevel level, long chunk) {
    }

    private static final Level0CatchupQueue<Catchup> CATCHUPS = new Level0CatchupQueue<>();
    private static int lastCatchupOverflowWarning;
    private static boolean catchupOverflowWarned;

    private static final Level0HandlePublication.Access<MinecraftServer, ServerLevel> PUBLICATION =
            new Level0HandlePublication.Access<>() {
                public MinecraftServer server(ServerLevel level) { return level.getServer(); }
                public boolean serverThread(MinecraftServer server) { return server.isSameThread(); }
                public Iterable<ServerLevel> levels(MinecraftServer server) { return server.getAllLevels(); }
                public boolean relevant(ServerLevel level) {
                    return ModDimensions.styleFor(level.dimension()) != null
                            || level.getChunkSource().getGenerator() instanceof Level0ChunkGenerator;
                }
                public void publish(ServerLevel level) { Level0SaveData.get(level); }
            };

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLevelLoad(LevelEvent.Load event) {
        LevelAccessor accessor = event.getLevel();
        if (accessor != null && !(accessor instanceof ServerLevel)) return; // client Load
        // In Forge 47.2.0 extra dimensions are put by DIMENSION key but Load
        // looks them up by LEVEL_STEM key, yielding null. Enumerate already
        // inserted levels synchronously here, still inside createLevels.
        Level0HandlePublication.onLoad((ServerLevel) accessor, ServerLifecycleHooks::getCurrentServer, PUBLICATION);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server == null || !server.isRunning()) {
            return;
        }
        // HIGHEST END priority: repairs precede the NORMAL-priority scheduler.
        // At most two due chunks per 20 ticks, no traversal of the whole backlog.
        CATCHUPS.drain(server.getTickCount(), Level0CatchupQueue.ATTEMPTS_PER_PASS, catchup -> {
            ServerLevel level = catchup.level();
            if (level.getServer() != server || server.getLevel(level.dimension()) != level) return true;
            return catchupChunk(level, catchup.chunk());
        });
        RELIGHTS.drain(server.getTickCount(), relight -> {
            ServerLevel level = relight.level();
            if (level.getServer() != server || !com.example.backrooms.config.BackroomsConfig.isModEnabled()) {
                return;
            }
            for (long cl : relight.chunks()) {
                ChunkAccess access = level.getChunk(ChunkPos.getX(cl), ChunkPos.getZ(cl), ChunkStatus.FULL, false);
                if (access instanceof LevelChunk chunk) {
                    touchLight(level, chunk, relight.yBot(), relight.yTop());
                }
            }
        });
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        RELIGHTS.clear();
        CATCHUPS.clear();
        catchupOverflowWarned = false;
        lastCatchupOverflowWarning = 0;
        Level0SaveData.clearHandles(event.getServer());
    }

    private static void deferCatchup(ServerLevel level, long chunk) {
        int tick = level.getServer().getTickCount();
        if (!CATCHUPS.add(new Catchup(level, chunk), tick)
                && (!catchupOverflowWarned || tick - lastCatchupOverflowWarning >= 1200)) {
            catchupOverflowWarned = true;
            lastCatchupOverflowWarning = tick;
            Level0Log.warn("catch-up queue full ({}); stale slices still block bumps, rediscovered by scheduler/load",
                    Level0CatchupQueue.MAX_PENDING);
        }
    }

    /** Bound work by loaded owner chunks, never by all SavedData carved entries. */
    static boolean deferStaleOwners(ServerLevel level, Level0SaveData data, int ccx, int ccz, int phase) {
        String room = Level0Layout.roomId(ccx, ccz);
        boolean stale = false;
        for (long cl : Level0Layout.chunksForCell(ccx, ccz)) {
            if (level.getChunk(ChunkPos.getX(cl), ChunkPos.getZ(cl), ChunkStatus.FULL, false) instanceof LevelChunk) {
                stale |= Level0CatchupProgress.deferIfStale(data.getCarvedPhase(cl, room), phase,
                        () -> deferCatchup(level, cl));
            }
        }
        return stale;
    }

    /** Retry uses the actual slice old phase, strict old/new guards, and no eligibility timer. */
    private static boolean catchupChunk(ServerLevel level, long cl) {
        ChunkAccess access = level.getChunk(ChunkPos.getX(cl), ChunkPos.getZ(cl), ChunkStatus.FULL, false);
        if (!(access instanceof LevelChunk chunk)) return true; // unloaded: discard, Load can rediscover
        if (!com.example.backrooms.config.BackroomsConfig.isModEnabled()) return false;
        String style = ModDimensions.styleFor(level.dimension());
        if (style == null) return true;
        Level0SaveData data = Level0SaveData.get(level);
        ChunkPos cp = chunk.getPos();
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        try {
            boolean complete = true;
            for (int cx = Math.floorDiv(cp.getMinBlockX(), Level0Constants.CELL);
                 cx <= Math.floorDiv(cp.getMaxBlockX(), Level0Constants.CELL); cx++) {
                for (int cz = Math.floorDiv(cp.getMinBlockZ(), Level0Constants.CELL);
                     cz <= Math.floorDiv(cp.getMaxBlockZ(), Level0Constants.CELL); cz++) {
                    if (Level0Layout.isSpawnCell(cx, cz)) continue;
                    complete &= catchupOwner(level, data, cl, cx, cz, style);
                }
            }
            return complete;
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    private static boolean catchupOwner(ServerLevel level, Level0SaveData data, long cl,
                                        int ccx, int ccz, String style) {
        String room = Level0Layout.roomId(ccx, ccz);
        long seed = level.getSeed();
        return Level0CatchupProgress.attempt(() -> data.getCarvedPhase(cl, room),
                () -> data.getPhaseOrZero(room),
                (oldPhase, newPhase) -> isFootprintFree(level, ccx, ccz, data, seed, oldPhase, newPhase),
                (oldPhase, newPhase) -> resetAndRecarve(level, data, seed, style, ccx, ccz, oldPhase));
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        LevelAccessor levelAccessor = event.getLevel();
        if (!(levelAccessor instanceof ServerLevel level)) {
            return;
        }
        if (ModDimensions.styleFor(level.dimension()) == null) {
            return; // not a managed dimension
        }
        if (!com.example.backrooms.config.BackroomsConfig.isModEnabled()) {
            return; // mod disabled in the config
        }
        if (!(event.getChunk() instanceof LevelChunk)) {
            return;
        }
        ChunkPos cp = event.getChunk().getPos();
        boolean isNew = event.isNewChunk();
        MinecraftServer server = level.getServer();
        // Always queue on the server: safe from any thread, with no fixed delay.
        server.tell(new TickTask(server.getTickCount(), () -> {
            if (server.isRunning()) {
                handleLoad(level, cp, isNew);
            }
        }));
    }

    private void handleLoad(ServerLevel level, ChunkPos cp, boolean isNewChunk) {
        ChunkAccess chunkAccess = level.getChunk(cp.x, cp.z, ChunkStatus.FULL, false);
        if (!(chunkAccess instanceof LevelChunk chunk)) {
            return; // the chunk unloaded while the task was queued
        }

        Level0SaveData data = Level0SaveData.get(level);
        long now = level.getGameTime();
        long chunkLong = chunk.getPos().toLong();
        // Use a local random source to leave level.random untouched, even on
        // the server thread. Delays need not be deterministic.
        net.minecraft.util.RandomSource delayRandom = net.minecraft.util.RandomSource.create();
        long seed = level.getSeed();

        // Predicates and generation must use the same dimension config and manifest.
        // Bindings stack: nested resetAndRecarve pops only its own binding.
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        try {

        // Restore missing anchor records if the block entity survived a crash
        // between placement and save. healChunkEntities removes orphaned
        // anchor records and stale lamp block entities.
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            if (be instanceof RealityAnchorBlockEntity anchor) {
                data.addAnchor(be.getBlockPos(), anchor.getRadiusChunks());
            }
        }
        healChunkEntities(chunk, data);

        int cellMinX = Math.floorDiv(cp.getMinBlockX(), Level0Constants.CELL);
        int cellMaxX = Math.floorDiv(cp.getMinBlockX() + 15, Level0Constants.CELL);
        int cellMinZ = Math.floorDiv(cp.getMinBlockZ(), Level0Constants.CELL);
        int cellMaxZ = Math.floorDiv(cp.getMinBlockZ() + 15, Level0Constants.CELL);

        for (int ccx = cellMinX; ccx <= cellMaxX; ccx++) {
            for (int ccz = cellMinZ; ccz <= cellMaxZ; ccz++) {
                if (Level0Layout.isSpawnCell(ccx, ccz)) {
                    continue; // spawn is always stable
                }
                String roomId = Level0Layout.roomId(ccx, ccz);
                // Read-only: a pristine room's first bump belongs to the scheduler.
                Level0SaveData.RoomState rs = data.peekRoom(roomId);
                int phase = rs != null ? rs.phase : 0;
                // New chunks record the phases actually used by decoration. The room
                // may have bumped between decoration and this queued load handler.
                int carved = data.getCarvedPhase(chunkLong, roomId);

                if (carved < phase) {
                    if (!catchupOwner(level, data, chunkLong, ccx, ccz, ModDimensions.styleFor(level.dimension()))) {
                        deferCatchup(level, chunkLong);
                    }
                } else if (!isNewChunk && rs != null && now >= rs.nextEligible
                        // Optional legacy load bump; normally only the scheduler bumps.
                        && com.example.backrooms.config.BackroomsConfig.current().regenLoadBump
                        && !deferStaleOwners(level, data, ccx, ccz, phase)
                        && isFootprintFree(level, ccx, ccz, data, seed, phase)) {
                    // Slices are current, the delay elapsed, and no player is too close.
                    int oldPhase = phase;
                    data.bumpRoom(roomId, now, delayRandom);
                    resetAndRecarve(level, data, level.getSeed(),
                            ModDimensions.styleFor(level.dimension()), ccx, ccz, oldPhase);
                }
            }
        }
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    /**
     * Reset and recarve the room footprint. Fill the reset bounds (the cell
     * expanded by {@code resetMargin}, plus the old and new footprints) with
     * base blocks to clear old geometry, then carve each room at its own phase.
     * Only loaded chunks are edited. Unloaded chunks catch up on Load; loaded
     * slices at a different old phase go through the bounded retry queue.
     * In-place edits do not fire Load events. Regeneration removes builds in
     * the reset area; anchors still block bumps.
     * {@code oldPhase} is the phase before the bump or catch-up. Base fill only
     * reaches y=0..CAP_Y, so the part of a tall tower above it is cleared separately.
     * The scheduler and debug force-bump both use this path.
     */
    static void resetAndRecarve(ServerLevel level, Level0SaveData data,
                                  long seed, String style, int ccx, int ccz, int oldPhase) {
        com.example.backrooms.config.LevelConfig rcfg =
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension());
        // Footprints and height helpers outside carve() need the same config/manifest.
        com.example.backrooms.config.BackroomsConfig.bind(rcfg);
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        try {
        int[] oldFpAll = Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, oldPhase);
        // Memoize the phases actually passed to this carve, not a later readback.
        java.util.Map<String, Integer> usedPhases = new java.util.HashMap<>();
        java.util.function.Function<String, Integer> phases =
                id -> usedPhases.computeIfAbsent(id, data::getPhaseOrZero);
        int newPhase = phases.apply(Level0Layout.roomId(ccx, ccz));
        // Include tall geometry in the client resync so sections above CAP_Y
        // do not retain floating columns or gaps where a tower should be.
        int topOld = Level0Prefabs.prefabTopYOf(seed, ccx, ccz, oldPhase);
        int topNew = Level0Prefabs.prefabTopYOf(seed, ccx, ccz, newPhase);
        int yTop = Math.max(Level0Constants.CAP_Y, Math.max(topOld, topNew));
        // Mirror yTop below the floor: resync shafts down to the void and deep
        // prefab sections so clients do not see old fill instead of shafts or basements.
        // Code-defined prefabs start at FLOOR_Y.
        int yBot = Math.min(Level0Constants.FLOOR_Y, Math.min(
                Level0Prefabs.prefabLowYOf(seed, ccx, ccz, oldPhase),
                Level0Prefabs.prefabLowYOf(seed, ccx, ccz, newPhase)));
        // Find the old tall footprint while the outer config binding is active.
        int[] oldFp = topOld > Level0Constants.CAP_Y
                ? Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, oldPhase) : null;
        int[] newFpAll = Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, newPhase);
        Level0RegenGeometry.Bounds bounds = Level0RegenGeometry.resetBounds(ccx, ccz,
                Level0Constants.CELL, rcfg.regenResetMargin, oldFpAll, newFpAll);
        int qx0 = bounds.x0();
        int qx1 = bounds.x1();
        int qz0 = bounds.z0();
        int qz1 = bounds.z1();
        // TPS optimization: only deep or hole phases (yBot < FLOOR_Y) need base
        // fill at y=0..30. Otherwise, fill only the playable range (31..37),
        // skipping reads and writes in deep layers and preserving player edits
        // below the floor. Set regen.splitMass=false to disable this optimization.
        boolean splitMass = rcfg.regenSplitMass;
        boolean dirtyResync = rcfg.regenDirtyResync;
        boolean needsDeep = yBot < Level0Constants.FLOOR_Y;
        java.util.List<Long> dirtyChunkList = dirtyResync ? new java.util.ArrayList<>() : null;
        boolean anyDirty = false;
        for (int chx = Math.floorDiv(qx0, 16); chx <= Math.floorDiv(qx1, 16); chx++) {
            for (int chz = Math.floorDiv(qz0, 16); chz <= Math.floorDiv(qz1, 16); chz++) {
                ChunkAccess chunkAccess = level.getChunk(chx, chz, ChunkStatus.FULL, false);
                if (!(chunkAccess instanceof LevelChunk chunk)) {
                    continue; // unloaded chunks catch up on load
                }
                String target = Level0Layout.roomId(ccx, ccz);
                boolean ownerSlice = Level0RegenBookkeeping.ownerSlice(chx, chz, ccx, ccz);
                if (ownerSlice && data.getCarvedPhase(chunk.getPos().toLong(), target) != oldPhase) {
                    // A different old phase needs its own reset footprint/top.
                    // Already-current slices need no retry; stale ones must not
                    // wait forever for an unload/reload to make progress.
                    Level0CatchupProgress.deferIfStale(data.getCarvedPhase(chunk.getPos().toLong(), target), newPhase,
                            () -> deferCatchup(level, chunk.getPos().toLong()));
                    continue;
                }
                Level0BlockOps.beginTracking();
                Level0BlockOps.DirtyBox box;
                try {
                    if (oldFp != null) {
                        // Clear high parts before restoring CEIL/CAP mass.
                        clearPrefabTop(chunk, oldFp, topOld);
                    }
                    if (rcfg.regenReset || oldFp != null) {
                        // Even reset=false must restore the removed high part's base.
                        if (splitMass && !needsDeep && oldFp == null) {
                            Level0BlockOps.fillBasePlayable(chunk, chx * 16, chz * 16, style,
                                    qx0, qx1, qz0, qz1);
                        } else {
                            Level0BlockOps.fillBase(chunk, chx * 16, chz * 16, style,
                                    qx0, qx1, qz0, qz1);
                        }
                    }
                    // Carve full interiors for the target, spawn, and footprint cells.
                    // Other cells get connectors only; column and lamp passes still
                    // run. That does not bring other stale interiors up to date.
                    java.util.Set<Long> fullCells = new java.util.HashSet<>();
                    fullCells.add((((long) ccx) << 32) | (ccz & 0xffffffffL));
                    for (int[] fpUnion : new int[][]{oldFpAll, newFpAll}) {
                        if (fpUnion != null) {
                            for (int ox = Math.floorDiv(fpUnion[0], Level0Constants.CELL);
                                 ox <= Math.floorDiv(fpUnion[2] - 1, Level0Constants.CELL); ox++) {
                                for (int oz = Math.floorDiv(fpUnion[1], Level0Constants.CELL);
                                     oz <= Math.floorDiv(fpUnion[3] - 1, Level0Constants.CELL); oz++) {
                                    fullCells.add((((long) ox) << 32) | (oz & 0xffffffffL));
                                }
                            }
                        }
                    }
                    java.util.function.BiPredicate<Integer, Integer> fullCell = (ox, oz) ->
                            (ox == ccx && oz == ccz)
                                    || Level0Layout.isSpawnCell(ox, oz)
                                    || fullCells.contains((((long) ox) << 32) | (oz & 0xffffffffL));
                    Level0ChunkGenerator.carveForRegen(chunk, level.getStructureManager(), seed, style, phases,
                            level::getBlockState, fullCell);
                } finally {
                    box = Level0BlockOps.finishTracking();
                }
                // Copy the bounds before the next chunk reuses the ThreadLocal box.
                boolean chunkDirty = box.dirty;
                int bwx0 = box.minX;
                int bwx1 = box.maxX;
                int bwz0 = box.minZ;
                int bwz1 = box.maxZ;
                int by0 = box.minY;
                int by1 = box.maxY;
                // Only the target's owner-cell slices received its full interior.
                // Foreign connectors/post-passes are partial: leave their stale
                // interior records alone, even when their phases were read by carve.
                long cl = ChunkPos.asLong(chx, chz);
                Level0RegenBookkeeping.completed(data, chx, chz, ccx, ccz, oldPhase, newPhase);
                if (dirtyResync && !chunkDirty) {
                    continue; // no blocks changed; nothing to send to clients
                }
                chunk.setUnsaved(true);
                if (dirtyResync && chunkDirty) {
                    resyncRecarvedChunkDirty(level, chunk, bwx0, bwx1, bwz0, bwz1, by0, by1,
                            yBot, yTop);
                    touchLightDirty(level, chunk, bwx0, bwx1, bwz0, bwz1, by0, by1,
                            yBot, yTop);
                    anyDirty = true;
                    dirtyChunkList.add(cl);
                } else {
                    resyncRecarvedChunk(level, chx, chz, yBot, yTop);
                    touchLight(level, chunk, yBot, yTop);
                    anyDirty = true;
                }
            }
        }
        // Run a delayed lighting repair. With dirty tracking, skip the follow-up
        // if the bump did not change any blocks.
        if (dirtyResync) {
            if (anyDirty) {
                scheduleFollowupRelightDirty(level, dirtyChunkList, yBot, yTop);
            }
        } else {
            scheduleFollowupRelight(level, qx0, qx1, qz0, qz1, yBot, yTop);
        }
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    /**
     * Repair block entity state in loaded chunks, including old worlds.
     * Both passes are cheap because a chunk has few block entities:
     * 1. Remove anchor records with no matching block and live block entity,
     *    or they will keep the area frozen indefinitely.
     * 2. Remove lamp block entities on incompatible blocks to avoid
     *    {@code invalid for ticking} and silent lamps.
     * Call on the server thread with a live LevelChunk, as {@code handleLoad} does.
     */
    private static void healChunkEntities(LevelChunk chunk, Level0SaveData data) {
        ChunkPos cp = chunk.getPos();
        for (BlockPos anchorPos : data.anchorsInChunk(cp.x, cp.z)) {
            BlockPos worldPos = anchorPos.immutable();
            boolean blockOk = chunk.getBlockState(worldPos).getBlock() instanceof RealityAnchorBlock;
            boolean beOk = chunk.getBlockEntity(worldPos) instanceof RealityAnchorBlockEntity;
            if (!blockOk || !beOk) {
                data.removeAnchor(worldPos);
            }
        }
        java.util.List<BlockPos> staleLamps = null;
        for (java.util.Map.Entry<BlockPos, BlockEntity> e : chunk.getBlockEntities().entrySet()) {
            if (e.getValue() instanceof LampBlockEntity lamp) {
                BlockPos worldPos = e.getKey();
                // Always remove leaked block entities from the wrong chunk's map.
                // They validate against masked local coordinates in this chunk
                // and can hum at the foreign position outside radius bookkeeping.
                boolean foreign = worldPos.getX() < cp.getMinBlockX() || worldPos.getX() > cp.getMaxBlockX()
                        || worldPos.getZ() < cp.getMinBlockZ() || worldPos.getZ() > cp.getMaxBlockZ();
                if (foreign || !lamp.getType().isValid(chunk.getBlockState(worldPos))) {
                    if (staleLamps == null) {
                        staleLamps = new java.util.ArrayList<>();
                    }
                    staleLamps.add(worldPos);
                }
            }
        }
        if (staleLamps != null) {
            for (BlockPos worldPos : staleLamps) {
                chunk.removeBlockEntity(worldPos);
            }
            // Mark the chunk unsaved so orphaned entities do not return from disk
            // and repeat "invalid for ticking" at the same positions on reload.
            chunk.setUnsaved(true);
            Level0Log.debug("healed {} stale lamp-BE in chunk {},{}",
                    staleLamps.size(), cp.x, cp.z);
        }
    }
    /**
     * Clear the old tall or raised-height prefab (body, R1/R2 shell, and slabs)
     * in a loaded chunk slice. Expand the footprint by two blocks in XZ and
     * clear y=CEIL_Y..topY. The caller checks that the chunk is loaded and
     * supplies the footprint and top. The smart setter removes incompatible lamp
     * block entities. Repeated clearing is a no-op; the next carve places the new top.
     */
    private static void clearPrefabTop(LevelChunk chunk, int[] fp, int topY) {
        if (fp == null) {
            return; // no tall section; the caller already checked topOld
        }
        ChunkPos cp = chunk.getPos();
        int wx0 = Math.max(fp[0] - 2, cp.getMinBlockX());
        int wx1 = Math.min(fp[2] + 1, cp.getMinBlockX() + 15);
        int wz0 = Math.max(fp[1] - 2, cp.getMinBlockZ());
        int wz1 = Math.min(fp[3] + 1, cp.getMinBlockZ() + 15);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int wx = wx0; wx <= wx1; wx++) {
            for (int wz = wz0; wz <= wz1; wz++) {
                for (int y = Level0Constants.CEIL_Y;
                     y <= topY; y++) {
                    int lx = wx - cp.getMinBlockX();
                    int lz = wz - cp.getMinBlockZ();
                    com.example.backrooms.world.gen.level0.Level0BlockOps.setBlockSmart(chunk,
                            pos.set(lx, y, lz),
                            net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /**
     * Resync clients after a live recarve. Call {@code blockChanged} explicitly:
     * {@code LevelChunk.setBlockState} does not send it. Without dirtyResync,
     * mark the whole chunk because connector, column, and lamp passes can write
     * outside the reset bounds. No neighbor or shape updates.
     * Holders without a ticking chunk ignore these marks; clients catch up when
     * they start tracking the chunk again.
     */
    private static void resyncRecarvedChunk(ServerLevel level, int chx, int chz,
                                            int yBot, int yTop) {
        com.example.backrooms.config.LevelConfig rcfg =
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension());
        if (!rcfg.regenResync) {
            return;
        }
        var cache = level.getChunkSource();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Resync the full chunk in XZ to clear stale hall ends and columns outside
        // the reset area. The Y range is still yBot..yTop (base fill, towers, shafts).
        for (int wx = chx * 16; wx <= chx * 16 + 15; wx++) {
            for (int wz = chz * 16; wz <= chz * 16 + 15; wz++) {
                // yTop includes tall towers above CAP_Y. yBot includes shafts
                // and deep prefab sections below FLOOR_Y.
                for (int y = yBot; y <= yTop; y++) {
                    cache.blockChanged(pos.set(wx, y, wz));
                }
            }
        }
    }

    /**
     * Follow-up lighting pass 40 ticks (2 seconds) after recarving.
     * Block and light updates arrive in separate packets. A client can receive
     * the new blocks first and show dark patches even if {@code debug light}
     * reports light on the server. Lighting usually catches up in a few ticks.
     * This pass requeues missed or pending checks and is cheap where lighting
     * already matches. Look up chunks again and skip any that have unloaded.
     */
    private static void scheduleFollowupRelight(ServerLevel level, int qx0, int qx1, int qz0, int qz1,
                                          int yBot, int yTop) {
        java.util.List<Long> chunks = new java.util.ArrayList<>();
        for (int chx = Math.floorDiv(qx0, 16); chx <= Math.floorDiv(qx1, 16); chx++) {
            for (int chz = Math.floorDiv(qz0, 16); chz <= Math.floorDiv(qz1, 16); chz++) {
                chunks.add(ChunkPos.asLong(chx, chz));
            }
        }
        scheduleFollowupRelightDirty(level, chunks, yBot, yTop);
    }

    /**
     * Explicit relight after edits. {@code LevelChunk.setBlockState} normally
     * notifies the light engine, but {@code checkBlock} repairs sections left
     * dark by earlier writes that bypassed it. Sample every other XZ position
     * from yBot to yTop, including tall and deep geometry, and check the entire
     * lamp layer: an unnotified write can miss a light source, and checking the
     * exact lamp position registers its emission with the engine.
     */
    private static void touchLight(ServerLevel level, LevelChunk chunk, int yBot, int yTop) {
        var engine = level.getChunkSource().getLightEngine();
        ChunkPos cp = chunk.getPos();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x += 2) {
            for (int z = 0; z < 16; z += 2) {
                for (int y = yBot; y <= yTop; y++) {
                    engine.checkBlock(pos.set(cp.getMinBlockX() + x, y, cp.getMinBlockZ() + z));
                }
            }
        }
        // Check the whole lamp layer: the stride-2 grid can miss lamp positions
        // on the %5 grid, and checkBlock must run at the light source.
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                engine.checkBlock(pos.set(cp.getMinBlockX() + x, Level0Constants.CEIL_Y,
                        cp.getMinBlockZ() + z));
            }
        }
    }

    /**
     * Dirty resync: send only the bounds of changed blocks, plus a one-block
     * XZ halo for neighbor lighting and shapes. Intersect Y with yBot..yTop.
     * The bounds are already in world coordinates; clamp to the chunk as a
     * precaution. Set {@code dirtyResync=false} to restore full resync.
     */
    private static void resyncRecarvedChunkDirty(ServerLevel level, LevelChunk chunk,
                                                 int bwx0, int bwx1, int bwz0, int bwz1,
                                                 int by0, int by1, int yBot, int yTop) {
        com.example.backrooms.config.LevelConfig rcfg =
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension());
        if (!rcfg.regenResync) {
            return;
        }
        ChunkPos cp = chunk.getPos();
        int wx0 = Math.max(bwx0 - 1, cp.getMinBlockX());
        int wx1 = Math.min(bwx1 + 1, cp.getMinBlockX() + 15);
        int wz0 = Math.max(bwz0 - 1, cp.getMinBlockZ());
        int wz1 = Math.min(bwz1 + 1, cp.getMinBlockZ() + 15);
        int y0 = Math.max(Math.min(by0, by1), yBot);
        int y1 = Math.min(Math.max(by0, by1), yTop);
        if (wx0 > wx1 || wz0 > wz1 || y0 > y1) {
            return;
        }
        var cache = level.getChunkSource();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int wx = wx0; wx <= wx1; wx++) {
            for (int wz = wz0; wz <= wz1; wz++) {
                for (int y = y0; y <= y1; y++) {
                    cache.blockChanged(pos.set(wx, y, wz));
                }
            }
        }
    }

    /**
     * Dirty relight: sample every other position in the dirty XZ bounds plus
     * a one-block halo so neighbors see changes in light emission. Clamp the
     * Y range to yBot..yTop. Check the CEIL_Y lamp layer only in dirty columns.
     */
    private static void touchLightDirty(ServerLevel level, LevelChunk chunk,
                                        int bwx0, int bwx1, int bwz0, int bwz1,
                                        int by0, int by1, int yBot, int yTop) {
        var engine = level.getChunkSource().getLightEngine();
        ChunkPos cp = chunk.getPos();
        int wx0 = Math.max(Math.min(bwx0, bwx1) - 1, cp.getMinBlockX());
        int wx1 = Math.min(Math.max(bwx0, bwx1) + 1, cp.getMinBlockX() + 15);
        int wz0 = Math.max(Math.min(bwz0, bwz1) - 1, cp.getMinBlockZ());
        int wz1 = Math.min(Math.max(bwz0, bwz1) + 1, cp.getMinBlockZ() + 15);
        int y0 = Math.max(Math.min(by0, by1) - 1, yBot);
        int y1 = Math.min(Math.max(by0, by1) + 1, yTop);
        if (wx0 > wx1 || wz0 > wz1 || y0 > y1) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int wx = wx0; wx <= wx1; wx++) {
            if ((wx - cp.getMinBlockX()) % 2 != 0) {
                continue;
            }
            for (int wz = wz0; wz <= wz1; wz++) {
                if ((wz - cp.getMinBlockZ()) % 2 != 0) {
                    continue;
                }
                for (int y = y0; y <= y1; y++) {
                    engine.checkBlock(pos.set(wx, y, wz));
                }
            }
        }
        // Check CEIL_Y in dirty columns even when it is outside by0..by1:
        // lamps are always at CEIL_Y.
        if (Level0Constants.CEIL_Y >= yBot && Level0Constants.CEIL_Y <= yTop) {
            for (int wx = Math.max(Math.min(bwx0, bwx1), cp.getMinBlockX());
                 wx <= Math.min(Math.max(bwx0, bwx1), cp.getMinBlockX() + 15); wx++) {
                for (int wz = Math.max(Math.min(bwz0, bwz1), cp.getMinBlockZ());
                     wz <= Math.min(Math.max(bwz0, bwz1), cp.getMinBlockZ() + 15); wz++) {
                    engine.checkBlock(pos.set(wx, Level0Constants.CEIL_Y, wz));
                }
            }
        }
    }

    /**
     * Delayed relight for chunks marked dirty by the bump, using the same
     * yBot..yTop range. Look up chunks again and skip any that have unloaded.
     */
    private static void scheduleFollowupRelightDirty(ServerLevel level, java.util.List<Long> dirtyChunks,
                                                      int yBot, int yTop) {
        if (dirtyChunks == null || dirtyChunks.isEmpty()) {
            return;
        }
        RELIGHTS.add(level.getServer().getTickCount(),
                new Relight(level, java.util.List.copyOf(dirtyChunks), yBot, yTop));
    }

    /**
     * Proposed bump: anchors cover BOTH phase write-sets, but player distance
     * stays legacy centre + current prefab, plus current roomRectOf occupancy.
     * No distance halo around roomRect or wholeChunks: playerNear=8 must still
     * allow a room-centre distance of 9 outside the current room, subject to
     * the legacy prefab-distance check.
     * Tradeoff: reset margins and connector/column/lamp post-passes can reach
     * outside this player guard, as can the new phase's footprint. Unlike
     * catch-up, this is not a guarantee of player safety over the write-set.
     */
    static boolean isFootprintFree(ServerLevel level, int ccx, int ccz,
                                    Level0SaveData data, long seed, int phase) {
        if (isWriteSetFrozen(level, data, seed, ccx, ccz, phase)) {
            return false;
        }
        double playerNear = com.example.backrooms.config.BackroomsConfig
                .levelForDimension(level.dimension()).regenPlayerNear;
        int centerX = ccx * Level0Constants.CELL + Level0Constants.CELL / 2;
        int centerZ = ccz * Level0Constants.CELL + Level0Constants.CELL / 2;
        int[] roomRect = Level0CellMath.roomRectOf(seed, ccx, ccz, phase);
        int[] prefab = Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, phase);
        for (Player player : level.players()) {
            if (Level0RegenPlayerPolicy.blocksProposedBump(player.getX(), player.getZ(), playerNear,
                    centerX, centerZ, roomRect, prefab)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Catch-up uses actual carved old/current new phases and strictly protects
     * players near the entire write-set. Do not reuse this policy for a bump.
     */
    static boolean isFootprintFree(ServerLevel level, int ccx, int ccz,
                                    Level0SaveData data, long seed, int oldPhase, int newPhase) {
        Level0RegenGeometry.Bounds bounds = writeBounds(level, seed, ccx, ccz, oldPhase, newPhase);
        if (isWriteSetFrozen(data, bounds)) {
            return false;
        }
        double playerNear = com.example.backrooms.config.BackroomsConfig
                .levelForDimension(level.dimension()).regenPlayerNear;
        // carveForRegen has whole-chunk connector/column/lamp post-passes, not
        // only the reset rectangle. Protect players anywhere in those chunks.
        for (Player player : level.players()) {
            if (Level0RegenPlayerPolicy.blocksCatchup(player.getX(), player.getZ(), playerNear, bounds)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Force-bump skips player distance but still protects anchors/spawn for
     * old AND proposed new phase. All footprint guards need dimension bindings.
     */
    static boolean isWriteSetFrozen(ServerLevel level, Level0SaveData data,
                                    long seed, int ccx, int ccz, int phase) {
        return isWriteSetFrozen(data, writeBounds(level, seed, ccx, ccz, phase, phase + 1));
    }

    private static Level0RegenGeometry.Bounds writeBounds(ServerLevel level, long seed,
                                                           int ccx, int ccz, int oldPhase, int newPhase) {
        com.example.backrooms.config.LevelConfig rcfg =
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension());
        return Level0RegenGeometry.resetBounds(ccx, ccz, Level0Constants.CELL, rcfg.regenResetMargin,
                Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, oldPhase),
                Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, newPhase)).wholeChunks();
    }

    private static boolean isWriteSetFrozen(Level0SaveData data, Level0RegenGeometry.Bounds bounds) {
        for (int chx = Math.floorDiv(bounds.x0(), 16); chx <= Math.floorDiv(bounds.x1(), 16); chx++) {
            for (int chz = Math.floorDiv(bounds.z0(), 16); chz <= Math.floorDiv(bounds.z1(), 16); chz++) {
                if (data.isChunkAnchored(ChunkPos.asLong(chx, chz))) {
                    return true;
                }
            }
        }
        int halo = 32;
        for (BlockPos anchorPos : data.anchorPositions()) {
            if (anchorPos.getX() >= bounds.x0() - halo && anchorPos.getX() <= bounds.x1() + halo
                    && anchorPos.getZ() >= bounds.z0() - halo && anchorPos.getZ() <= bounds.z1() + halo) {
                return true;
            }
        }
        return false;
    }
}

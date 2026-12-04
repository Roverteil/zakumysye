package com.example.backrooms.world.level0;

import com.example.backrooms.block.RealityAnchorBlock;
import com.example.backrooms.block.entity.LampBlockEntity;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.level0.Level0BlockOps;
import com.example.backrooms.world.gen.level0.Level0CellMath;
import com.example.backrooms.world.gen.level0.Level0Constants;
import com.example.backrooms.world.gen.level0.Level0Prefabs;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0PrefabSliceStamp;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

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

    /** Check the bounded neighborhood, including protruding prefab slices. */
    static boolean deferStaleOwners(ServerLevel level, Level0SaveData data, int ccx, int ccz, int phase) {
        Owner owner = new Owner(ccx, ccz);
        boolean stale = false;
        if (phase == 0) return false;
        var transition = transition(level, data, level.getSeed(), owner, phase - 1, phase);
        var bounds = transition.impact();
        for (int x = Math.floorDiv(bounds.x0(), 16); x <= Math.floorDiv(bounds.x1() - 1, 16); x++) {
            for (int z = Math.floorDiv(bounds.z0(), 16); z <= Math.floorDiv(bounds.z1() - 1, 16); z++) {
                if (!(level.getChunk(x, z, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
                long cl = chunk.getPos().toLong();
                Rect rect = Rect.chunk(chunk.getPos());
                var previous = data.getPrefabSlices(cl);
                var stamped = previous.get(owner);
                if ((Level0SliceRegen.owner(chunk.getPos()).equals(owner)
                        && data.getCarvedPhase(cl, owner.id()) < phase)
                        || (stamped != null && stamped.phase() < phase)
                        || (data.tracksPrefabSlices(cl) && transition.changed(rect)
                        && !previous.equals(transition.after().stamps(rect)))) {
                    deferCatchup(level, cl);
                    stale = true;
                }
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
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        try {
            return catchupSlice(level, data, chunk, style);
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    private static boolean catchupSlice(ServerLevel level, Level0SaveData data, LevelChunk chunk, String style) {
        ChunkPos cp = chunk.getPos();
        Owner owner = Level0SliceRegen.owner(cp);
        if (Level0Layout.isSpawnCell(owner.x(), owner.z())) return true;
        long cl = cp.toLong();
        long seed = level.getSeed();
        Function<String, Integer> phases = phaseSnapshot(data);
        int oldPhase = data.getCarvedPhase(cl, owner.id());
        int phase = phases.apply(owner.id());
        boolean staleOwner = oldPhase < phase;
        Rect rect = Rect.chunk(cp);
        var previous = data.getPrefabSlices(cl);
        if (!staleOwner && previous.isEmpty()
                && Level0PrefabSlices.possibleOwners(rect.expanded(2 * Level0PrefabSlices.reach())).stream()
                .noneMatch(other -> phases.apply(other.id()) > 0)) return true;

        var plan = Level0ChunkGenerator.prefabPlan(level.getStructureManager(), seed, phases);
        var desired = plan.stamps(rect);
        if (!staleOwner && previous.equals(desired)) return true;
        if (!staleOwner && !data.tracksPrefabSlices(cl) && desired.equals(
                Level0ChunkGenerator.prefabPlan(level.getStructureManager(), seed, ignored -> 0).stamps(rect))) {
            return true; // An untouched legacy slice is not evidence that phase zero was erased.
        }
        var bounds = Level0SliceRegen.bounds(rect);
        if (isWriteSetFrozen(data, bounds)) return false;
        for (Player player : level.players()) {
            if (Level0RegenPlayerPolicy.blocksCatchup(player.getX(), player.getZ(),
                    BackroomsConfig.current().regenPlayerNear, bounds)) return false;
        }
        if (!data.tracksPrefabSlices(cl)) previous = withLegacyOwner(previous, seed, owner, oldPhase);
        recarveSlice(level, data, chunk, seed, style, phases, plan,
                previous, desired, staleOwner ? rect : null);
        if (staleOwner) Level0RegenBookkeeping.completed(data, cp.x, cp.z, owner.x(), owner.z(), oldPhase, phase);
        return true;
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

        boolean caughtUp = catchupSlice(level, data, chunk, ModDimensions.styleFor(level.dimension()));
        if (!caughtUp) deferCatchup(level, chunkLong);
        for (int ccx = cellMinX; ccx <= cellMaxX; ccx++) {
            for (int ccz = cellMinZ; ccz <= cellMaxZ; ccz++) {
                if (Level0Layout.isSpawnCell(ccx, ccz)) {
                    continue; // spawn is always stable
                }
                String roomId = Level0Layout.roomId(ccx, ccz);
                // Read-only: a pristine room's first bump belongs to the scheduler.
                Level0SaveData.RoomState rs = data.peekRoom(roomId);
                int phase = rs != null ? rs.phase : 0;
                if (caughtUp && !isNewChunk && rs != null && now >= rs.nextEligible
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

    private static Function<String, Integer> phaseSnapshot(Level0SaveData data) {
        Map<String, Integer> cache = new HashMap<>();
        return id -> cache.computeIfAbsent(id, data::getPhaseOrZero);
    }

    private record Transition(Level0PrefabSlices before, Level0PrefabSlices after,
                              Function<String, Integer> phases, Rect ordinary, Rect impact) {
        boolean changed(Rect chunk) {
            return !before.stamps(chunk).equals(after.stamps(chunk));
        }
    }

    private static Transition transition(ServerLevel level, Level0SaveData data, long seed,
                                         Owner target, int oldPhase, int newPhase) {
        var snapshot = phaseSnapshot(data);
        String id = target.id();
        Function<String, Integer> phases = key -> id.equals(key) ? newPhase : snapshot.apply(key);
        var before = Level0ChunkGenerator.prefabPlan(level.getStructureManager(), seed,
                key -> id.equals(key) ? oldPhase : snapshot.apply(key));
        var after = Level0ChunkGenerator.prefabPlan(level.getStructureManager(), seed, phases);
        int margin = BackroomsConfig.current().regenResetMargin;
        return new Transition(before, after, phases, Rect.cell(target).expanded(margin),
                Level0SliceRegen.impact(target, margin, before, after));
    }

    /** A pre-slice world only wrote the prefab inside its geometric owner. */
    private static Map<Owner, Level0PrefabSliceStamp> withLegacyOwner(
            Map<Owner, Level0PrefabSliceStamp> stamps, long seed, Owner owner, int phase) {
        if (stamps.containsKey(owner)) return stamps;
        var fp = Level0Prefabs.prefabFootprintOf(seed, owner.x(), owner.z(), phase);
        if (fp == null) return stamps;
        var rect = new Rect(fp[0], fp[1], fp[2], fp[3]).expanded(Level0PrefabSlices.WRITE_MARGIN)
                .intersection(Rect.cell(owner));
        var previous = new HashMap<>(stamps);
        previous.put(owner, new Level0PrefabSliceStamp(owner, phase, rect,
                Level0Prefabs.prefabLowYOf(seed, owner.x(), owner.z(), phase),
                Level0Prefabs.prefabTopYOf(seed, owner.x(), owner.z(), phase)));
        return previous;
    }

    /** Apply a bump only to loaded slices. Unloaded slices reconcile on load. */
    static void resetAndRecarve(ServerLevel level, Level0SaveData data,
                                long seed, String style, int ccx, int ccz, int oldPhase) {
        Owner target = new Owner(ccx, ccz);
        int newPhase = data.getPhaseOrZero(target.id());
        var change = transition(level, data, seed, target, oldPhase, newPhase);
        Rect bounds = change.impact();
        for (int x = Math.floorDiv(bounds.x0(), 16); x <= Math.floorDiv(bounds.x1() - 1, 16); x++) {
            for (int z = Math.floorDiv(bounds.z0(), 16); z <= Math.floorDiv(bounds.z1() - 1, 16); z++) {
                if (!(level.getChunk(x, z, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
                ChunkPos cp = chunk.getPos();
                Owner owner = Level0SliceRegen.owner(cp);
                if (Level0Layout.isSpawnCell(owner.x(), owner.z())) continue;
                Rect rect = Rect.chunk(cp);
                boolean own = owner.equals(target);
                Rect ordinary = change.ordinary().intersects(rect) ? change.ordinary() : null;
                if (ordinary == null && !change.changed(rect)) continue;
                long cl = cp.toLong();
                int carved = data.getCarvedPhase(cl, owner.id());
                if (carved != (own ? oldPhase : change.phases().apply(owner.id()))) {
                    if (carved < change.phases().apply(owner.id())) deferCatchup(level, cl);
                    continue;
                }

                var previous = data.getPrefabSlices(cl);
                var desired = change.after().stamps(rect);
                if (!data.tracksPrefabSlices(cl)) {
                    previous = withLegacyOwner(previous, seed, owner, carved);
                } else if (!previous.equals(change.before().stamps(rect))) {
                    // This bump must not adopt unrelated, deferred claims in the same chunk.
                    deferCatchup(level, cl);
                    continue;
                }
                recarveSlice(level, data, chunk, seed, style, change.phases(), change.after(),
                        previous, desired, ordinary);
                Level0RegenBookkeeping.completed(data, x, z, ccx, ccz, oldPhase, newPhase);
            }
        }
    }

    private static void recarveSlice(ServerLevel level, Level0SaveData data, LevelChunk chunk,
                                     long seed, String style, Function<String, Integer> phases,
                                     Level0PrefabSlices plan,
                                     Map<Owner, Level0PrefabSliceStamp> previous,
                                     Map<Owner, Level0PrefabSliceStamp> desired, Rect ordinary) {
        ChunkPos cp = chunk.getPos();
        var regions = Level0SliceRegen.regions(Rect.chunk(cp), ordinary, Level0SliceRegen.owner(cp), previous, desired);
        if (regions.isEmpty()) return;
        LevelConfig config = BackroomsConfig.current();
        int yBot = config.regenSplitMass
                ? regions.stream().mapToInt(Level0SliceRegen.Region::lowY).min().orElse(Level0Constants.FLOOR_Y)
                : Level0Constants.BOTTOM_CAP_Y;
        int yTop = regions.stream().mapToInt(region -> Math.max(region.oldTopY(), region.newTopY()))
                .max().orElse(Level0Constants.CAP_Y);
        Level0BlockOps.beginTracking();
        Level0BlockOps.DirtyBox dirty;
        try {
            for (var region : regions) {
                Rect r = region.rect();
                if (region.oldTopY() > Level0Constants.CAP_Y) {
                    clearPrefabTop(chunk, r, region.oldTopY());
                }
                if (!config.regenReset && !region.resetRequired()) continue;
                if (!config.regenSplitMass || region.lowY() < Level0Constants.FLOOR_Y) {
                    Level0BlockOps.fillBaseDeep(chunk, cp.getMinBlockX(), cp.getMinBlockZ(), style,
                            r.x0(), r.x1() - 1, r.z0(), r.z1() - 1);
                }
                Level0BlockOps.fillBasePlayable(chunk, cp.getMinBlockX(), cp.getMinBlockZ(), style,
                        r.x0(), r.x1() - 1, r.z0(), r.z1() - 1);
            }
            Level0BlockOps.limitWrites((x, z) -> {
                for (var region : regions) if (region.contains(x, z)) return true;
                return false;
            }, () -> Level0ChunkGenerator.carveForRegen(chunk, level.getStructureManager(), seed, style, phases,
                    level::getBlockState, plan));
        } finally {
            dirty = Level0BlockOps.finishTracking();
        }
        data.setPrefabSlices(cp.toLong(), desired);
        if (!dirty.dirty) return;
        yBot = Math.min(yBot, dirty.minY);
        yTop = Math.max(yTop, dirty.maxY);
        chunk.setUnsaved(true);
        if (config.regenDirtyResync) {
            resyncRecarvedChunkDirty(level, chunk, dirty.minX, dirty.maxX, dirty.minZ, dirty.maxZ,
                    dirty.minY, dirty.maxY, yBot, yTop);
            touchLightDirty(level, chunk, dirty.minX, dirty.maxX, dirty.minZ, dirty.maxZ,
                    dirty.minY, dirty.maxY, yBot, yTop);
        } else {
            resyncRecarvedChunk(level, cp.x, cp.z, yBot, yTop);
            touchLight(level, chunk, yBot, yTop);
        }
        scheduleFollowupRelightDirty(level, List.of(cp.toLong()), yBot, yTop);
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
    /** Clear the part of an old slice above the base mass. */
    private static void clearPrefabTop(LevelChunk chunk, Rect slice, int topY) {
        ChunkPos cp = chunk.getPos();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int wx = slice.x0(); wx < slice.x1(); wx++) {
            for (int wz = slice.z0(); wz < slice.z1(); wz++) {
                for (int y = Level0Constants.CAP_Y + 1; y <= topY; y++) {
                    Level0BlockOps.setBlockSmart(chunk, pos.set(wx - cp.getMinBlockX(), y, wz - cp.getMinBlockZ()),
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
     * Force-bump skips player distance but still protects anchors/spawn for
     * old AND proposed new phase. All footprint guards need dimension bindings.
     */
    static boolean isWriteSetFrozen(ServerLevel level, Level0SaveData data,
                                    long seed, int ccx, int ccz, int phase) {
        int margin = BackroomsConfig.current().regenResetMargin;
        var target = Level0RegenGeometry.resetBounds(ccx, ccz, Level0Constants.CELL, margin,
                Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, phase),
                Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, phase + 1)).wholeChunks();
        if (isWriteSetFrozen(data, target)) return true;
        var change = transition(level, data, seed, new Owner(ccx, ccz), phase, phase + 1);
        var impact = change.impact();
        for (int x = Math.floorDiv(impact.x0(), 16); x <= Math.floorDiv(impact.x1() - 1, 16); x++) {
            for (int z = Math.floorDiv(impact.z0(), 16); z <= Math.floorDiv(impact.z1() - 1, 16); z++) {
                var rect = Rect.chunk(new ChunkPos(x, z));
                if (change.changed(rect) && isWriteSetFrozen(data, Level0SliceRegen.bounds(rect))) return true;
            }
        }
        return false;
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

package com.example.backrooms.world.level0;

import com.example.backrooms.block.RealityAnchorBlock;
import com.example.backrooms.block.entity.LampBlockEntity;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.entity.YellowSlime;
import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.RealityAnchorProtection;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.Level0ChunkGenerator.DoorWallColumn;
import com.example.backrooms.world.gen.Level0ChunkGenerator.DoorWallPlan;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.LevelPalettes;
import com.example.backrooms.world.gen.level0.Level0BlockOps;
import com.example.backrooms.world.gen.level0.Level0CellMath;
import com.example.backrooms.world.gen.level0.Level0Constants;
import com.example.backrooms.world.gen.level0.Level0Prefabs;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0PrefabSliceStamp;
import com.example.backrooms.world.level0.Level0DoorWallRepair.Edit;
import com.example.backrooms.world.level0.Level0DoorWallRepair.Evidence;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.TickTask;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Level 0 instability regenerates rooms out of players' sight.
 * {@link Level0RegenScheduler} handles scheduled phase bumps. On chunk load,
 * recarve stale slices while protecting anchors and nearby players.
 * {@code regen.loadBump} enables legacy load-time bumps (default: false).
 * Targeted doorway repairs reconcile flanks outside the reset.
 * Other connector and column dependencies are not tracked.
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
        var transition = transition(level, data, level.getSeed(), owner, phase - 1);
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
        return catchupGeometry(level, data, chunk, style)
                && applyDependencyChanges(level, data, chunk, false)
                && catchupDoorWalls(level, data, chunk, style, phaseSnapshot(data));
    }

    private static boolean catchupGeometry(ServerLevel level, Level0SaveData data, LevelChunk chunk, String style) {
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
        var update = new SliceUpdate(chunk, previous, desired, staleOwner ? rect : null);
        var safety = new Level0RegenSafety(level, true);
        var transientWrites = new ArrayList<Level0RegenSafety.Placement>();
        previewSlice(level, seed, style, phases, plan, update, safety, transientWrites);
        if (!safety.allows(transientWrites)) return false;
        recarveSlice(level, data, chunk, seed, style, phases, plan,
                previous, desired, staleOwner ? rect : null);
        if (staleOwner) Level0RegenBookkeeping.completed(data, cp.x, cp.z, owner.x(), owner.z(), oldPhase, phase);
        return true;
    }

    private static boolean catchupDoorWalls(ServerLevel level, Level0SaveData data, LevelChunk chunk,
                                            String style, Function<String, Integer> phases) {
        LevelConfig config = BackroomsConfig.current();
        if (!repairsDoorWalls(config)) return true;
        ChunkPos cp = chunk.getPos();
        Owner owner = Level0SliceRegen.owner(cp);
        if (Level0Layout.isSpawnCell(owner.x(), owner.z())) return true;
        Rect rect = Rect.chunk(cp);
        long seed = level.getSeed();
        long cl = cp.toLong();
        if (!data.hasBackedDoorWalls(cl) && Level0PrefabSlices.possibleOwners(rect.expanded(3 * Level0Constants.CELL
                 + 2 * Level0PrefabSlices.reach())).stream().noneMatch(other -> phases.apply(other.id()) > 0)) {
            return true;
        }
        var plan = Level0ChunkGenerator.prefabPlan(level.getStructureManager(), seed, phases);
        var desired = Level0ChunkGenerator.doorWallPlan(level.getStructureManager(), seed, phases, plan, rect);
        var paletteWall = LevelPalettes.get(style).wall();
        var trim = Level0ChunkGenerator.doorTrim(style);
        var repairs = matchingDoorWalls(data, chunk, paletteWall, trim, desired, desired.backed(), desired.low());
        if (repairs.isEmpty()) return true;

        if (data.getCarvedPhase(cl, owner.id()) < phases.apply(owner.id())) return false;
        var bounds = Level0SliceRegen.bounds(rect);
        if (isWriteSetFrozen(data, bounds)) return false;
        for (Player player : level.players()) {
            if (Level0RegenPlayerPolicy.blocksCatchup(player.getX(), player.getZ(), config.regenPlayerNear, bounds)) {
                return false;
            }
        }
        var safety = new Level0RegenSafety(level, true);
        if (safety.canMatter(rect)) previewWalls(safety, chunk, repairs, paletteWall, trim);
        if (!safety.allows(List.of())) return false;
        return applyDoorWalls(level, data, chunk, paletteWall, trim, repairs, false);
    }

    private static boolean repairsDoorWalls(LevelConfig config) {
        return config.regenReset && config.partitionsEnabled && config.neckLowP > 0;
    }

    private static List<Edit> matchingDoorWalls(Level0SaveData data, LevelChunk chunk, BlockState wall, BlockState trim,
            DoorWallPlan desired, List<DoorWallColumn> restore, List<DoorWallColumn> lower) {
        long cl = chunk.getPos().toLong();
        var savedSlices = data.getPrefabSlices(cl).values();
        List<Edit> result = new ArrayList<>();
        for (var column : restore) {
            var sides = desired.supports().get(column);
            if (sides != null && Level0DoorWallRepair.matchesLowWall(chunk, column, wall, trim)
                    && savedSlices.stream().noneMatch(slice -> slice.writes().contains(column.x(), column.z()))) {
                result.add(new Edit(column, true, sides));
            }
        }
        for (var column : lower) {
            var sides = desired.clearance().get(column);
            if (sides != null && data.hasBackedDoorWall(cl, column)
                    && Level0DoorWallRepair.matchesFullWall(chunk, column, wall, trim)
                    && savedSlices.stream().noneMatch(slice -> slice.writes().contains(column.x(), column.z()))) {
                result.add(new Edit(column, false, sides));
            }
        }
        return result;
    }

    private static Boolean fullInLoadedChunk(ServerLevel level, BlockPos side) {
        int cx = Math.floorDiv(side.getX(), 16), cz = Math.floorDiv(side.getZ(), 16);
        if (!(level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) return null;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = Level0Constants.WALL_MIN_Y; y <= Level0Constants.WALL_MAX_Y; y++) {
            if (chunk.getBlockState(pos.set(side.getX(), y, side.getZ())).isAir()) return false;
        }
        return true;
    }

    private static boolean applyDoorWalls(ServerLevel level, Level0SaveData data, LevelChunk chunk,
                                          BlockState wall, BlockState trim, List<Edit> repairs, boolean inBump) {
        var cache = level.getChunkSource();
        var light = cache.getLightEngine();
        long cl = chunk.getPos().toLong();
        boolean complete = true;
        for (Edit edit : repairs) {
            var column = edit.column();
            boolean stillApplicable = edit.full() ? Level0DoorWallRepair.matchesLowWall(chunk, column, wall, trim)
                    : data.hasBackedDoorWall(cl, column)
                        && Level0DoorWallRepair.matchesFullWall(chunk, column, wall, trim);
            if (!stillApplicable) continue;
            Evidence evidence = Level0DoorWallRepair.evidence(edit, side -> fullInLoadedChunk(level, side));
            if (evidence != Evidence.READY) {
                if (evidence == Evidence.MISSING || inBump) complete = false;
                continue;
            }
            Consumer<BlockPos> changed = pos -> {
                cache.blockChanged(pos);
                light.checkBlock(pos);
            };
            if (edit.full()) {
                discardSlimes(level, new AABB(column.x(), column.lowHeight() + 1, column.z(),
                        column.x() + 1, Level0Constants.WALL_MAX_Y + 1, column.z() + 1));
                Level0DoorWallRepair.restore(chunk, column, wall, changed);
            } else {
                Level0DoorWallRepair.lower(chunk, column, changed);
            }
            data.replaceBackedDoorWalls(cl, old -> old.x() == column.x() && old.z() == column.z(),
                    edit.full() ? List.of(column) : List.of());
            chunk.setUnsaved(true);
        }
        return complete;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onBreakDoorWall(BlockEvent.BreakEvent event) {
        forgetDoorWallEdit(event.getLevel(), event.getPos());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlaceDoorWall(BlockEvent.EntityPlaceEvent event) {
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                forgetDoorWallEdit(event.getLevel(), snapshot.getPos());
            }
        } else {
            forgetDoorWallEdit(event.getLevel(), event.getPos());
        }
    }

    private static void forgetDoorWallEdit(LevelAccessor accessor, BlockPos pos) {
        if (pos.getY() >= Level0Constants.WALL_MIN_Y && pos.getY() <= Level0Constants.WALL_MAX_Y
                && accessor instanceof ServerLevel level && level.getServer().isSameThread()
                && ModDimensions.styleFor(level.dimension()) != null) {
            Level0SaveData.get(level).forgetBackedDoorWall(pos);
        }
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
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        try {

        // Repair the active anchor index if the block entity and index were saved
        // at different times. healChunkEntities removes orphaned
        // anchor records and stale lamp block entities.
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            if (be instanceof RealityAnchorBlockEntity anchor) {
                anchor.updateProtection(level);
            }
        }
        healChunkEntities(chunk, data);

        int cellMinX = Math.floorDiv(cp.getMinBlockX(), Level0Constants.CELL);
        int cellMaxX = Math.floorDiv(cp.getMinBlockX() + 15, Level0Constants.CELL);
        int cellMinZ = Math.floorDiv(cp.getMinBlockZ(), Level0Constants.CELL);
        int cellMaxZ = Math.floorDiv(cp.getMinBlockZ() + 15, Level0Constants.CELL);

        String style = ModDimensions.styleFor(level.dimension());
        boolean caughtUp = catchupSlice(level, data, chunk, style);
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
                        && !deferStaleOwners(level, data, ccx, ccz, phase)) {
                    var change = transition(level, data, seed, new Owner(ccx, ccz), phase);
                    if (isFootprintFree(level, data, change, change.currentRoom(seed))) {
                        tryBump(level, data, seed, style, change, now, delayRandom, true);
                    }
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

    record Transition(Owner target, int oldPhase, Level0PrefabSlices before, Level0PrefabSlices after,
                      Function<String, Integer> oldPhases, Function<String, Integer> phases, Rect ordinary, Rect impact) {
        boolean changed(Rect chunk) {
            return !before.stamps(chunk).equals(after.stamps(chunk));
        }

        int[] currentRoom(long seed) {
            return before.call(() -> Level0CellMath.roomRectOf(seed, target.x(), target.z(), oldPhase));
        }
    }

    static Transition transition(ServerLevel level, Level0SaveData data, long seed, Owner target, int oldPhase) {
        var snapshot = phaseSnapshot(data);
        String id = target.id();
        Function<String, Integer> phases = key -> id.equals(key) ? oldPhase + 1 : snapshot.apply(key);
        Function<String, Integer> oldPhases = key -> id.equals(key) ? oldPhase : snapshot.apply(key);
        var before = Level0ChunkGenerator.prefabPlan(level.getStructureManager(), seed, oldPhases);
        var after = Level0ChunkGenerator.prefabPlan(level.getStructureManager(), seed, phases);
        int margin = BackroomsConfig.current().regenResetMargin;
        return new Transition(target, oldPhase, before, after, oldPhases, phases, Rect.cell(target).expanded(margin),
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

    private record WallUpdate(LevelChunk chunk, List<Edit> edits) {
    }

    static final class PendingBump {
        private final ServerLevel level;
        private final Object resources;
        private final Level0SaveData data;
        private final long revision;
        private final LevelConfig config;
        private final com.example.backrooms.config.PrefabManifest manifest;
        private final Owner target;
        private final int oldPhase;
        private final Transition change;
        final Level0DependencyRegen.Planner planner;

        private PendingBump(ServerLevel level, Level0SaveData data, long seed, String style, Transition change) {
            this.level = level;
            resources = level.getServer().getResourceManager();
            this.data = data;
            revision = data.phaseRevision();
            config = BackroomsConfig.current();
            manifest = BackroomsConfig.currentManifest();
            this.target = change.target();
            this.oldPhase = change.oldPhase();
            this.change = change;
            var templates = level.getStructureManager();
            var before = new Level0ChunkGenerator.DependencyRenderer(templates, seed, style, change.oldPhases(), change.before());
            var after = new Level0ChunkGenerator.DependencyRenderer(templates, seed, style, change.phases(), change.after());
            Rect walls = repairsDoorWalls(config)
                    ? change.impact().expanded(2 * Level0Constants.CELL + 1) : null;
            planner = new Level0DependencyRegen.Planner(level, seed, style, change.impact(), walls, before, after);
        }

        boolean isCurrent(Level0SaveData current) {
            return data == current && revision == data.phaseRevision()
                    && resources == level.getServer().getResourceManager()
                    && config == BackroomsConfig.current() && manifest == BackroomsConfig.currentManifest()
                    && oldPhase == data.getPhaseOrZero(target.id());
        }

        int oldPhase() {
            return oldPhase;
        }

        Transition change() {
            return change;
        }
    }

    static PendingBump beginBump(ServerLevel level, Level0SaveData data, long seed, String style,
                                  Transition change) {
        return new PendingBump(level, data, seed, style, change);
    }

    static boolean tryBump(ServerLevel level, Level0SaveData data, long seed, String style,
                           Transition change, long now, RandomSource delayRandom, boolean protectSight) {
        var pending = beginBump(level, data, seed, style, change);
        pending.planner.prepareLoadedWalls();
        if (checkBumpWalls(level, data, style, pending.change, pending.planner.walls) == null) return false;
        while (!pending.planner.complete()) pending.planner.step();
        return finishBump(level, data, seed, style, pending, now, delayRandom, protectSight);
    }

    static boolean finishBump(ServerLevel level, Level0SaveData data, long seed, String style,
                              PendingBump pending, long now, RandomSource delayRandom) {
        return finishBump(level, data, seed, style, pending, now, delayRandom, true);
    }

    private static boolean finishBump(ServerLevel level, Level0SaveData data, long seed, String style,
                                      PendingBump pending, long now, RandomSource delayRandom, boolean protectSight) {
        if (!pending.planner.complete() || !pending.isCurrent(data)) return false;
        Owner target = pending.target;
        int oldPhase = pending.oldPhase;
        int newPhase = oldPhase + 1;
        var change = pending.change;
        var walls = checkBumpWalls(level, data, style, change, pending.planner.walls);
        if (walls == null) return false;
        var dependents = pending.planner.dependents;
        for (var entry : dependents.entrySet()) {
            long cl = entry.getKey();
            if (level.getChunk(ChunkPos.getX(cl), ChunkPos.getZ(cl), ChunkStatus.FULL, false)
                    instanceof LevelChunk chunk
                    && dependencyBlocked(level, data, chunk, entry.getValue(), true)) return false;
        }
        var slices = bumpSlices(level, data, seed, target, oldPhase, change);
        if (!safeCommit(level, data, seed, style, change, slices, dependents, walls, protectSight)) return false;
        synchronized (data) {
            data.bumpRoom(target.id(), now, delayRandom);
            dependents.forEach(data::mergeDependencyChanges);
        }
        for (var slice : slices) {
            var cp = slice.chunk.getPos();
            recarveSlice(level, data, slice.chunk, seed, style, change.phases(), change.after(),
                    slice.previous, slice.desired, slice.ordinary);
            Level0RegenBookkeeping.completed(data, cp.x, cp.z, target.x(), target.z(), oldPhase, newPhase);
        }
        for (long cl : dependents.keySet()) {
            if (level.getChunk(ChunkPos.getX(cl), ChunkPos.getZ(cl), ChunkStatus.FULL, false)
                    instanceof LevelChunk chunk && !applyDependencyChanges(level, data, chunk, true)) {
                deferCatchup(level, cl);
            }
        }
        if (!walls.isEmpty()) {
            BlockState wall = LevelPalettes.get(style).wall(), trim = Level0ChunkGenerator.doorTrim(style);
            for (WallUpdate update : walls) {
                if (!applyDoorWalls(level, data, update.chunk(), wall, trim, update.edits(), true)) {
                    deferCatchup(level, update.chunk().getPos().toLong());
                }
            }
        }
        return true;
    }

    private static boolean safeCommit(ServerLevel level, Level0SaveData data, long seed, String style,
            Transition change, List<SliceUpdate> slices, Map<Long, Map<Integer, Level0DependencyPatch.Change>> dependents,
            List<WallUpdate> walls, boolean protectSight) {
        var safety = new Level0RegenSafety(level, protectSight);
        var transientWrites = new ArrayList<Level0RegenSafety.Placement>();
        var recarved = new HashMap<Long, SliceUpdate>();
        for (var slice : slices) {
            recarved.put(slice.chunk.getPos().toLong(), slice);
            previewSlice(level, seed, style, change.phases(), change.after(), slice, safety, transientWrites);
        }
        for (var entry : dependents.entrySet()) {
            long cl = entry.getKey();
            if (!(level.getChunk(ChunkPos.getX(cl), ChunkPos.getZ(cl), ChunkStatus.FULL, false)
                    instanceof LevelChunk chunk) || !safety.canMatter(Rect.chunk(chunk.getPos()))) continue;
            var slice = recarved.get(cl);
            var owner = Level0SliceRegen.owner(chunk.getPos());
            if (slice == null && data.getCarvedPhase(cl, owner.id()) < change.phases().apply(owner.id())) continue;
            var composed = new HashMap<>(data.getDependencyChanges(cl));
            mergeChanges(composed, entry.getValue());
            previewDependencies(chunk, safety, composed, slice == null ? data.getPrefabSlices(cl) : slice.desired,
                    transientWrites);
        }
        if (!walls.isEmpty()) {
            var paletteWall = LevelPalettes.get(style).wall();
            var trim = Level0ChunkGenerator.doorTrim(style);
            for (var update : walls) {
                if (safety.canMatter(Rect.chunk(update.chunk.getPos()))) {
                    previewWalls(safety, update.chunk, update.edits, paletteWall, trim);
                }
            }
        }
        return safety.allows(transientWrites);
    }

    private static void previewSlice(ServerLevel level, long seed, String style, Function<String, Integer> phases,
            Level0PrefabSlices plan, SliceUpdate slice, Level0RegenSafety safety,
            List<Level0RegenSafety.Placement> transientWrites) {
        if (!safety.canMatter(Rect.chunk(slice.chunk.getPos()))) return;
        var preview = new Level0RegenPreview(level, slice.chunk, safety::nearBody, transientWrites);
        paintSlice(level, preview, seed, style, phases, plan, slice.regions());
        preview.collect(safety.states);
    }

    private static void mergeChanges(Map<Integer, Level0DependencyPatch.Change> into,
                                     Map<Integer, Level0DependencyPatch.Change> changes) {
        changes.forEach((key, value) -> into.compute(key,
                (ignored, prior) -> Level0DependencyPatch.compose(prior, value)));
    }

    private static void previewDependencies(LevelChunk chunk, Level0RegenSafety safety,
            Map<Integer, Level0DependencyPatch.Change> changes, Map<Owner, Level0PrefabSliceStamp> slices,
            List<Level0RegenSafety.Placement> transientWrites) {
        for (var entry : changes.entrySet()) {
            var pos = Level0DependencyPatch.position(chunk.getPos(), entry.getKey());
            var change = entry.getValue();
            var be = chunk.getBlockEntity(pos);
            if (safety.afterAt(pos).equals(change.before())
                    && slices.values().stream().noneMatch(s -> s.writes().contains(pos.getX(), pos.getZ()))
                    && (be == null || be instanceof LampBlockEntity || safety.states.containsKey(pos))) {
                safety.states.put(pos, change.after());
                if (!change.after().isAir() && safety.nearBody(pos)) {
                    transientWrites.add(new Level0RegenSafety.Placement(pos, change.after()));
                }
            }
        }
    }

    private static void previewWalls(Level0RegenSafety safety, LevelChunk chunk, List<Edit> repairs,
                                     BlockState wall, BlockState trim) {
        for (var edit : repairs) {
            var column = edit.column();
            int top = edit.full() ? column.lowHeight() : Level0Constants.WALL_MAX_Y;
            if (!Level0DoorWallRepair.matchesProfile(column, wall, trim, top, safety::afterAt,
                    pos -> safety.states.containsKey(pos) ? safety.afterAt(pos).hasBlockEntity()
                            : chunk.getBlockEntity(pos) != null)) continue;
            if (Level0DoorWallRepair.evidence(edit, side -> {
                if (!safety.known(side)) return null;
                var pos = new BlockPos.MutableBlockPos();
                for (int y = Level0Constants.WALL_MIN_Y; y <= Level0Constants.WALL_MAX_Y; y++) {
                    if (safety.afterAt(pos.set(side.getX(), y, side.getZ())).isAir()) return false;
                }
                return true;
            }) != Evidence.READY) continue;
            for (int y = column.lowHeight() + 1; y <= Level0Constants.WALL_MAX_Y; y++) {
                var pos = new BlockPos(column.x(), y, column.z());
                safety.states.put(pos, edit.full() ? wall : Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static boolean dependencyBlocked(ServerLevel level, Level0SaveData data, LevelChunk chunk,
            Map<Integer, Level0DependencyPatch.Change> changes, boolean inBump) {
        ChunkPos cp = chunk.getPos();
        var bounds = Level0SliceRegen.bounds(Rect.chunk(cp));
        if (!inBump) {
            if (isWriteSetFrozen(data, bounds)) return true;
            for (Player player : level.players()) {
                if (Level0RegenPlayerPolicy.blocksCatchup(player.getX(), player.getZ(),
                        BackroomsConfig.current().regenPlayerNear, bounds)) return true;
            }
            return false;
        }
        for (var entry : changes.entrySet()) {
            BlockPos pos = Level0DependencyPatch.position(cp, entry.getKey());
            if (!chunk.getBlockState(pos).equals(entry.getValue().before())) continue;
            if (isWriteSetFrozen(level, data, bounds)) return true;
            for (Player player : level.players()) {
                if (!player.isSpectator()
                        && player.getBoundingBox().intersects(pos.getX(), pos.getY(), pos.getZ(),
                                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1)) return true;
            }
        }
        return false;
    }

    private static boolean applyDependencyChanges(ServerLevel level, Level0SaveData data, LevelChunk chunk,
                                                  boolean inBump) {
        ChunkPos cp = chunk.getPos();
        long cl = cp.toLong();
        var changes = data.getDependencyChanges(cl);
        if (changes.isEmpty()) return true;
        var owner = Level0SliceRegen.owner(cp);
        if (data.getCarvedPhase(cl, owner.id()) < data.getPhaseOrZero(owner.id())
                || dependencyBlocked(level, data, chunk, changes, inBump)) return false;
        if (!inBump) {
            var safety = new Level0RegenSafety(level, true);
            if (safety.canMatter(Rect.chunk(cp))) {
                var transientWrites = new ArrayList<Level0RegenSafety.Placement>();
                previewDependencies(chunk, safety, changes, data.getPrefabSlices(cl), transientWrites);
                if (!safety.allows(transientWrites)) return false;
            }
        }
        var savedSlices = data.getPrefabSlices(cl).values();
        var cache = level.getChunkSource();
        var light = cache.getLightEngine();
        var completed = new ArrayList<Integer>();
        for (var entry : changes.entrySet()) {
            int key = entry.getKey();
            var change = entry.getValue();
            BlockPos pos = Level0DependencyPatch.position(cp, key);
            if (chunk.getBlockState(pos).equals(change.before())
                    && savedSlices.stream().noneMatch(slice -> slice.writes().contains(pos.getX(), pos.getZ()))
                    && (chunk.getBlockEntity(pos) == null || chunk.getBlockEntity(pos) instanceof LampBlockEntity)) {
                if (!change.after().getCollisionShape(level, pos).isEmpty()) {
                    discardSlimes(level, new AABB(pos));
                }
                com.example.backrooms.world.gen.level0.Level0Lamps.writeLampState(chunk,
                        cp.getMinBlockX(), cp.getMinBlockZ(), level.getSeed(),
                        pos.getX(), pos.getY(), pos.getZ(), change.after());
                cache.blockChanged(pos);
                light.checkBlock(pos);
                chunk.setUnsaved(true);
            }
            completed.add(key);
        }
        data.completeDependencyChanges(cl, completed);
        return true;
    }

    private static List<WallUpdate> checkBumpWalls(ServerLevel level, Level0SaveData data, String style,
                                                  Transition change,
                                                  Map<Long, Level0DependencyRegen.WallChange> planned) {
        if (planned.isEmpty()) return List.of();
        BlockState wall = LevelPalettes.get(style).wall(), trim = Level0ChunkGenerator.doorTrim(style);
        List<WallUpdate> result = new ArrayList<>();
        for (var entry : planned.entrySet()) {
            long cl = entry.getKey();
            if (!(level.getChunk(ChunkPos.getX(cl), ChunkPos.getZ(cl), ChunkStatus.FULL, false)
                    instanceof LevelChunk chunk)) continue;
            ChunkPos cp = chunk.getPos();
            Owner owner = Level0SliceRegen.owner(cp);
            Rect rect = Rect.chunk(cp);
            var editPlan = entry.getValue();
            var repairs = matchingDoorWalls(data, chunk, wall, trim, editPlan.after(),
                    editPlan.restore(), editPlan.lower());
            if (repairs.isEmpty()) continue;
            if (data.getCarvedPhase(cl, owner.id()) != change.oldPhases().apply(owner.id())
                    || (data.tracksPrefabSlices(cl) && !data.getPrefabSlices(cl).equals(change.before().stamps(rect)))) {
                deferCatchup(level, cl);
                return null;
            }
            for (var edit : repairs) {
                var column = edit.column();
                var write = new Rect(column.x(), column.z(), column.x() + 1, column.z() + 1);
                if (isWriteSetFrozen(level, data, Level0SliceRegen.bounds(write))) return null;
                for (Player player : level.players()) {
                    if (!player.isSpectator() && Level0DoorWallRepair.intersectsTop(column, player.getBoundingBox())) {
                        return null;
                    }
                }
            }
            result.add(new WallUpdate(chunk, repairs));
        }
        return result;
    }

    private record SliceUpdate(LevelChunk chunk, Map<Owner, Level0PrefabSliceStamp> previous,
                               Map<Owner, Level0PrefabSliceStamp> desired, Rect ordinary) {
        List<Level0SliceRegen.Region> regions() {
            var cp = chunk.getPos();
            return Level0SliceRegen.regions(Rect.chunk(cp), ordinary, Level0SliceRegen.owner(cp), previous, desired);
        }
    }

    private static List<SliceUpdate> bumpSlices(ServerLevel level, Level0SaveData data, long seed,
                                                Owner target, int oldPhase, Transition change) {
        List<SliceUpdate> slices = new ArrayList<>();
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
                slices.add(new SliceUpdate(chunk, previous, desired, ordinary));
            }
        }
        return slices;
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
        for (var region : regions) {
            boolean restoreFullMass = !config.regenSplitMass && (config.regenReset || region.resetRequired());
            discardSlimes(level, region.boundsForRecarve(restoreFullMass));
        }
        Level0BlockOps.beginTracking();
        Level0BlockOps.DirtyBox dirty;
        List<DoorWallColumn> backed;
        try {
            backed = paintSlice(level, chunk, seed, style, phases, plan, regions);
        } finally {
            dirty = Level0BlockOps.finishTracking();
        }
        data.replaceBackedDoorWalls(cp.toLong(),
                column -> regions.stream().anyMatch(region -> region.contains(column.x(), column.z())),
                backed.stream().filter(column -> regions.stream().anyMatch(region ->
                        (config.regenReset || region.resetRequired()) && region.contains(column.x(), column.z()))).toList());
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

    private static void discardSlimes(ServerLevel level, AABB bounds) {
        level.getEntitiesOfClass(YellowSlime.class, bounds).forEach(YellowSlime::discardForRegeneration);
    }

    private static List<DoorWallColumn> paintSlice(ServerLevel level, ChunkAccess chunk, long seed, String style,
            Function<String, Integer> phases, Level0PrefabSlices plan, List<Level0SliceRegen.Region> regions) {
        if (regions.isEmpty()) return List.of();
        var cp = chunk.getPos();
        var config = BackroomsConfig.current();
        for (var region : regions) {
            Rect r = region.rect();
            if (region.oldTopY() > Level0Constants.CAP_Y) clearPrefabTop(chunk, r, region.oldTopY());
            if (!config.regenReset && !region.resetRequired()) continue;
            if (!config.regenSplitMass || region.lowY() <= Level0Constants.UNDER_FLOOR_Y) {
                Level0BlockOps.restoreBelowFloor(chunk, cp.getMinBlockX(), cp.getMinBlockZ(),
                        r.x0(), r.x1() - 1, r.z0(), r.z1() - 1,
                        config.regenSplitMass ? region.lowY() : Level0Constants.BOTTOM_CAP_Y);
            }
            Level0BlockOps.fillBasePlayable(chunk, cp.getMinBlockX(), cp.getMinBlockZ(), style,
                    r.x0(), r.x1() - 1, r.z0(), r.z1() - 1);
        }
        return Level0BlockOps.withWriteLimit((x, z) -> {
            for (var region : regions) if (region.contains(x, z)) return true;
            return false;
        }, () -> Level0ChunkGenerator.carveForRegen(chunk, level.getStructureManager(), seed, style, phases, plan));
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
            boolean beOk = chunk.getBlockEntity(worldPos) instanceof RealityAnchorBlockEntity anchor
                    && anchor.isOn(RealityAnchorBlockEntity.ANCHOR);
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
    private static void clearPrefabTop(ChunkAccess chunk, Rect slice, int topY) {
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
     * stays legacy centre + current accepted prefab, plus current room occupancy.
     * No distance halo around roomRect or wholeChunks: playerNear=8 must still
     * allow a room-centre distance of 9 outside the current room, subject to
     * the legacy prefab-distance check.
     * This is a coarse gate; final safety is checked against the actual writes.
     */
    static boolean isFootprintFree(ServerLevel level, Level0SaveData data, Transition change, int[] roomRect) {
        if (isWriteSetFrozen(level, data, change)) {
            return false;
        }
        double playerNear = com.example.backrooms.config.BackroomsConfig
                .levelForDimension(level.dimension()).regenPlayerNear;
        int ccx = change.target().x(), ccz = change.target().z();
        int centerX = ccx * Level0Constants.CELL + Level0Constants.CELL / 2;
        int centerZ = ccz * Level0Constants.CELL + Level0Constants.CELL / 2;
        int[] prefab = footprint(change.before().accepted(ccx, ccz));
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
    static boolean isWriteSetFrozen(Level0SaveData data, Transition change) {
        return isWriteSetFrozen(null, data, change);
    }

    static boolean isWriteSetFrozen(@Nullable ServerLevel level, Level0SaveData data, Transition change) {
        int margin = BackroomsConfig.current().regenResetMargin;
        int ccx = change.target().x(), ccz = change.target().z();
        var target = Level0RegenGeometry.resetBounds(ccx, ccz, Level0Constants.CELL, margin,
                footprint(change.before().accepted(ccx, ccz)), footprint(change.after().accepted(ccx, ccz))).wholeChunks();
        if (isWriteSetFrozen(level, data, target)) return true;
        var impact = change.impact();
        for (int x = Math.floorDiv(impact.x0(), 16); x <= Math.floorDiv(impact.x1() - 1, 16); x++) {
            for (int z = Math.floorDiv(impact.z0(), 16); z <= Math.floorDiv(impact.z1() - 1, 16); z++) {
                var rect = Rect.chunk(new ChunkPos(x, z));
                if (change.changed(rect) && isWriteSetFrozen(level, data, Level0SliceRegen.bounds(rect))) return true;
            }
        }
        return false;
    }

    private static int[] footprint(Level0PrefabSlices.Slice slice) {
        return slice == null ? null : slice.footprint().bounds();
    }

    private static boolean isWriteSetFrozen(Level0SaveData data, Level0RegenGeometry.Bounds bounds) {
        return isWriteSetFrozen(null, data, bounds);
    }

    private static boolean isWriteSetFrozen(@Nullable ServerLevel level, Level0SaveData data,
                                            Level0RegenGeometry.Bounds bounds) {
        int minX = Math.floorDiv(bounds.x0(), 16), maxX = Math.floorDiv(bounds.x1(), 16);
        int minZ = Math.floorDiv(bounds.z0(), 16), maxZ = Math.floorDiv(bounds.z1(), 16);
        for (int chx = minX; chx <= maxX; chx++) {
            for (int chz = minZ; chz <= maxZ; chz++) {
                if (data.isChunkAnchored(ChunkPos.asLong(chx, chz))) {
                    if (level != null) RealityAnchorProtection.signalPreventedBump(level, data, minX, minZ, maxX, maxZ);
                    return true;
                }
            }
        }
        return false;
    }
}

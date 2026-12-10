package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.Level0ChunkGenerator.DoorWallColumn;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.saveddata.SavedData;

import com.example.backrooms.world.gen.level0.Level0Constants;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0PrefabSliceStamp;
import com.example.backrooms.world.level0.Level0DependencyPatch.Change;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

import java.io.File;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Persistent Level 0 instability state, stored per dimension.
 * Rooms track their layout phase and the next eligible tick.
 * Anchors map block positions to radii in chunks. Build-protection flags are
 * deliberately omitted: regeneration removes unanchored builds.
 *
 * One lock protects the state and the entire file save. The server publishes
 * the handle in {@code LevelEvent.Load} before world generation, so workers
 * never access storage or wait on server-thread tasks. RoomState is immutable.
 */
public class Level0SaveData extends SavedData {
    public static final class RoomState {
        public final int phase;
        public final long nextEligible;

        private RoomState(int phase, long nextEligible) {
            this.phase = phase;
            this.nextEligible = nextEligible;
        }
    }

    private static final Map<ServerLevel, Level0SaveData> HANDLES = new ConcurrentHashMap<>();

    private final Map<String, RoomState> rooms = new HashMap<>();
    private final Map<BlockPos, Integer> anchors = new HashMap<>();
    /** Chunk -> (room -> slice phase). Does not track phases of dependent neighboring halves. */
    private final Map<Long, Map<String, Integer>> carved = new HashMap<>();
    private final Map<Long, Map<Owner, Level0PrefabSliceStamp>> prefabSlices = new HashMap<>();
    private final LongSet sliceTracking = new LongOpenHashSet();
    private final Map<Long, Set<DoorWallColumn>> backedDoorWalls = new HashMap<>();
    private final Map<Long, Map<Integer, Change>> dependencyChanges = new HashMap<>();

    /** Omit phase 0 entries from Rooms and Carved. */
    public static final boolean SAVE_HYGIENE_ENABLED = true;
    /** Use an exponential delay instead of a uniform 3-8 minute delay. */
    public static final boolean EXPONENTIAL_DELAY_ENABLED = true;
    /** Look up frozen chunks in O(1) instead of scanning anchors. */
    public static final boolean FROZEN_CACHE_ENABLED = true;
    /** Exponential regeneration delay: mean 1/lambda = 4800 ticks (~4 min), clamped to [200, 9600] (10 s to 8 min). */
    public static final double REGEN_LAMBDA = 1.0 / 4800.0;
    public static final long REGEN_DELAY_MIN_TICKS = 200L;
    public static final long REGEN_DELAY_MAX_TICKS = 9600L;
    /**
     * Anchor radius in chunks. The default is R=1 (3x3); R=0 covers only
     * the anchor's chunk, and R=2 covers 5x5. R&lt;0 can leave players permanently
     * hidden; R&gt;2 increases rebuild time and memory ({@code (2R+1)^2} entries)
     * and compromises seclusion. Clamp NBT values silently on read and write.
     */
    public static final int ANCHOR_RADIUS_MIN = 0;
    public static final int ANCHOR_RADIUS_MAX = 2;

    /** Clamp the anchor radius to [0, 2]. */
    public static int clampAnchorRadius(int r) {
        if (r < ANCHOR_RADIUS_MIN) {
            return ANCHOR_RADIUS_MIN;
        }
        if (r > ANCHOR_RADIUS_MAX) {
            return ANCHOR_RADIUS_MAX;
        }
        return r;
    }
    /** Cache of chunks frozen by spawn or anchors. Rebuilt on anchor add/remove and on load. */
    private final LongSet frozenCache = new LongOpenHashSet();

    public Level0SaveData() {
        rebuildFrozenCacheLocked();
    }

    public static Level0SaveData get(ServerLevel level) {
        Level0SaveData data = HANDLES.get(level);
        if (data != null) {
            return data;
        }
        if (!level.getServer().isSameThread()) {
            // A missing lifecycle publication is a bug, not permission to race the
            // storage HashMap or join the server (which may be waiting for worldgen).
            throw new IllegalStateException("Level0SaveData not published before worldgen: " + level.dimension());
        }
        data = level.getDataStorage().computeIfAbsent(Level0SaveData::load, Level0SaveData::new,
                "backrooms_level0");
        HANDLES.put(level, data);
        return data;
    }

    static void clearHandles(net.minecraft.server.MinecraftServer server) {
        // ServerStopped, not LevelEvent.Unload: worldgen must have drained first.
        HANDLES.keySet().removeIf(level -> level.getServer() == server);
    }

    @Override
    public synchronized void save(File file) {
        // Vanilla clears dirty AFTER save(CompoundTag) and file I/O. Locking only
        // the NBT method loses worker mutations made before that final dirty=false.
        super.save(file);
    }

    @Override
    public synchronized void setDirty(boolean dirty) {
        super.setDirty(dirty);
    }

    @Override
    public synchronized boolean isDirty() {
        return super.isDirty();
    }

    public static Level0SaveData load(CompoundTag tag) {
        Level0SaveData data = new Level0SaveData();
        int droppedRooms = 0;
        ListTag roomList = tag.getList("Rooms", Tag.TAG_COMPOUND);
        for (int i = 0; i < roomList.size(); i++) {
            CompoundTag t = roomList.getCompound(i);
            int phase = t.getInt("Phase");
            if (SAVE_HYGIENE_ENABLED && phase <= 0) {
                droppedRooms++;
                continue; // no record is needed for the pristine phase
            }
            data.rooms.put(t.getString("Id"), new RoomState(phase, t.getLong("Next")));
        }
        ListTag anchorList = tag.getList("Anchors", Tag.TAG_COMPOUND);
        for (int i = 0; i < anchorList.size(); i++) {
            CompoundTag t = anchorList.getCompound(i);
            if (!t.getBoolean("Active")) continue; // Old entries only recorded placement.
            data.anchors.put(new BlockPos(t.getInt("X"), t.getInt("Y"), t.getInt("Z")),
                    clampAnchorRadius(t.getInt("R")));
        }
        int droppedCarved = 0;
        ListTag carvedList = tag.getList("Carved", Tag.TAG_COMPOUND);
        for (int i = 0; i < carvedList.size(); i++) {
            CompoundTag t = carvedList.getCompound(i);
            long chunk = t.getLong("Chunk");
            Map<String, Integer> perRoom = new HashMap<>();
            ListTag rl = t.getList("Rooms", Tag.TAG_COMPOUND);
            for (int j = 0; j < rl.size(); j++) {
                CompoundTag r = rl.getCompound(j);
                int phase = r.getInt("Phase");
                if (SAVE_HYGIENE_ENABLED && phase <= 0) {
                    droppedCarved++;
                    continue; // pristine slices default to phase 0; nothing to store
                }
                perRoom.put(r.getString("Id"), phase);
            }
            if (!perRoom.isEmpty()) {
                data.carved.put(chunk, perRoom);
            }
        }
        for (long chunk : tag.getLongArray("PrefabSliceTracking")) {
            data.sliceTracking.add(chunk);
        }
        ListTag sliceList = tag.getList("PrefabSlices", Tag.TAG_COMPOUND);
        for (int i = 0; i < sliceList.size(); i++) {
            CompoundTag t = sliceList.getCompound(i);
            long chunk = t.getLong("Chunk");
            Owner owner = new Owner(t.getInt("X"), t.getInt("Z"));
            Rect rect = new Rect(t.getInt("X0"), t.getInt("Z0"), t.getInt("X1"), t.getInt("Z1"));
            int lowY = t.getInt("LowY");
            int topY = t.getInt("TopY");
            if (rect.x0() < rect.x1() && rect.z0() < rect.z1() && rect.intersects(Rect.chunk(new ChunkPos(chunk)))
                    && lowY >= Level0Constants.BOTTOM_CAP_Y && topY <= Level0Constants.PREFAB_MAX_TOP_Y
                    && lowY <= topY) {
                data.prefabSlices.computeIfAbsent(chunk, ignored -> new HashMap<>()).put(owner,
                        new Level0PrefabSliceStamp(owner, t.getInt("Phase"), rect,
                                lowY, topY));
                data.sliceTracking.add(chunk);
            }
        }
        ListTag doorList = tag.getList("BackedDoorWalls", Tag.TAG_COMPOUND);
        for (int i = 0; i < doorList.size(); i++) {
            CompoundTag t = doorList.getCompound(i);
            long chunk = t.getLong("Chunk");
            ChunkPos cp = new ChunkPos(chunk);
            for (int packed : t.getIntArray("Columns")) {
                if (packed < 0 || packed >= 512) continue;
                data.backedDoorWalls.computeIfAbsent(chunk, ignored -> new HashSet<>()).add(
                        new DoorWallColumn(cp.getMinBlockX() + (packed & 15),
                                cp.getMinBlockZ() + ((packed >>> 4) & 15),
                                Level0Constants.WALL_MIN_Y + 1 + (packed >>> 8)));
            }
        }
        ListTag dependencyList = tag.getList("DependencyChanges", Tag.TAG_COMPOUND);
        LongSet seenChunks = new LongOpenHashSet();
        for (int i = 0; i < dependencyList.size(); i++) {
            CompoundTag t = dependencyList.getCompound(i);
            if (!t.contains("Chunk", Tag.TAG_LONG)) continue;
            long chunk = t.getLong("Chunk");
            if (!seenChunks.add(chunk)) {
                data.dependencyChanges.remove(chunk);
                continue;
            }
            var changes = Level0DependencyPatch.read(t);
            if (!changes.isEmpty()) data.dependencyChanges.put(chunk, changes);
        }
        data.rebuildFrozenCacheLocked();
        if (droppedRooms > 0 || droppedCarved > 0) {
            Level0Log.debug("save hygiene: dropped {} phase-0 rooms, {} phase-0 carved entries on load",
                    droppedRooms, droppedCarved);
        }
        return data;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag) {
        ListTag roomList = new ListTag();
        for (Map.Entry<String, RoomState> e : rooms.entrySet()) {
            if (SAVE_HYGIENE_ENABLED && e.getValue().phase <= 0) {
                continue; // phase 0 is represented by no record
            }
            CompoundTag t = new CompoundTag();
            t.putString("Id", e.getKey());
            t.putInt("Phase", e.getValue().phase);
            t.putLong("Next", e.getValue().nextEligible);
            roomList.add(t);
        }
        tag.put("Rooms", roomList);
        ListTag anchorList = new ListTag();
        for (Map.Entry<BlockPos, Integer> e : anchors.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putInt("X", e.getKey().getX());
            t.putInt("Y", e.getKey().getY());
            t.putInt("Z", e.getKey().getZ());
            t.putInt("R", e.getValue());
            t.putBoolean("Active", true);
            anchorList.add(t);
        }
        tag.put("Anchors", anchorList);
        ListTag carvedList = new ListTag();
        for (Map.Entry<Long, Map<String, Integer>> e : carved.entrySet()) {
            ListTag rl = new ListTag();
            for (Map.Entry<String, Integer> r : e.getValue().entrySet()) {
                if (SAVE_HYGIENE_ENABLED && r.getValue() <= 0) {
                    continue;
                }
                CompoundTag rt = new CompoundTag();
                rt.putString("Id", r.getKey());
                rt.putInt("Phase", r.getValue());
                rl.add(rt);
            }
            if (rl.isEmpty()) {
                continue;
            }
            CompoundTag t = new CompoundTag();
            t.putLong("Chunk", e.getKey());
            t.put("Rooms", rl);
            carvedList.add(t);
        }
        tag.put("Carved", carvedList);
        ListTag sliceList = new ListTag();
        for (var entry : prefabSlices.entrySet()) {
            for (var slice : entry.getValue().values()) {
                CompoundTag t = new CompoundTag();
                t.putLong("Chunk", entry.getKey());
                t.putInt("X", slice.owner().x());
                t.putInt("Z", slice.owner().z());
                t.putInt("Phase", slice.phase());
                t.putInt("X0", slice.writes().x0());
                t.putInt("Z0", slice.writes().z0());
                t.putInt("X1", slice.writes().x1());
                t.putInt("Z1", slice.writes().z1());
                t.putInt("LowY", slice.lowY());
                t.putInt("TopY", slice.topY());
                sliceList.add(t);
            }
        }
        tag.put("PrefabSlices", sliceList);
        tag.putLongArray("PrefabSliceTracking", sliceTracking.toLongArray());
        ListTag doorList = new ListTag();
        for (var entry : backedDoorWalls.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putLong("Chunk", entry.getKey());
            t.putIntArray("Columns", entry.getValue().stream().mapToInt(column ->
                    (column.x() & 15) | ((column.z() & 15) << 4)
                            | ((column.lowHeight() - Level0Constants.WALL_MIN_Y - 1) << 8)).sorted().toArray());
            doorList.add(t);
        }
        if (!doorList.isEmpty()) tag.put("BackedDoorWalls", doorList);
        if (dependencyChanges.isEmpty()) {
            tag.remove("DependencyChanges");
        } else {
            ListTag dependencyList = new ListTag();
            dependencyChanges.forEach((chunk, changes) ->
                    dependencyList.add(Level0DependencyPatch.write(chunk, changes)));
            tag.put("DependencyChanges", dependencyList);
        }
        return tag;
    }

    public synchronized void mergeDependencyChanges(long chunk, Map<Integer, Change> delta) {
        if (delta.isEmpty()) return;
        var pending = dependencyChanges.get(chunk);
        if (pending == null) pending = new HashMap<>();
        boolean changed = false;
        for (var entry : delta.entrySet()) {
            Integer key = entry.getKey();
            Change next = entry.getValue();
            if (key == null || !Level0DependencyPatch.isValidKey(key) || next == null) continue;
            Change previous = pending.get(key);
            Change merged = Level0DependencyPatch.compose(previous, next);
            if (Objects.equals(previous, merged)) continue;
            if (merged == null) pending.remove(key);
            else pending.put(key, merged);
            changed = true;
        }
        if (!changed) return;
        if (pending.isEmpty()) dependencyChanges.remove(chunk);
        else dependencyChanges.put(chunk, pending);
        setDirty();
    }

    public synchronized Map<Integer, Change> getDependencyChanges(long chunk) {
        var pending = dependencyChanges.get(chunk);
        return pending == null ? Map.of() : Map.copyOf(pending);
    }

    public synchronized void completeDependencyChanges(long chunk, Collection<Integer> done) {
        var pending = dependencyChanges.get(chunk);
        if (pending == null || !pending.keySet().removeAll(done)) return;
        if (pending.isEmpty()) dependencyChanges.remove(chunk);
        setDirty();
    }

    /** Rebase only against a normally generated chunk after its carve pipeline has finished. */
    public synchronized void rebaseGeneratedDependencies(ChunkAccess generated) {
        ChunkPos pos = generated.getPos();
        long chunk = pos.toLong();
        var pending = dependencyChanges.get(chunk);
        if (pending == null) return;
        boolean changed = false;
        for (var it = pending.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            Change previous = entry.getValue();
            var actual = generated.getBlockState(Level0DependencyPatch.position(pos, entry.getKey()));
            if (actual.equals(previous.after())) it.remove();
            else if (!actual.equals(previous.before())) entry.setValue(new Change(actual, previous.after()));
            else continue;
            changed = true;
        }
        if (!changed) return;
        if (pending.isEmpty()) dependencyChanges.remove(chunk);
        setDirty();
    }

    public synchronized boolean tracksPrefabSlices(long chunk) {
        return sliceTracking.contains(chunk);
    }

    public synchronized Map<Owner, Level0PrefabSliceStamp> getPrefabSlices(long chunk) {
        var slices = prefabSlices.get(chunk);
        return slices == null ? Map.of() : Map.copyOf(slices);
    }

    public synchronized void setPrefabSlices(long chunk, Map<Owner, Level0PrefabSliceStamp> slices) {
        var previous = prefabSlices.get(chunk);
        boolean newlyTracked = sliceTracking.add(chunk);
        if (!newlyTracked && (slices.equals(previous) || (previous == null && slices.isEmpty()))) {
            return;
        }
        if (slices.isEmpty()) {
            prefabSlices.remove(chunk);
        } else {
            prefabSlices.put(chunk, Map.copyOf(slices));
        }
        setDirty();
    }

    public synchronized boolean hasBackedDoorWall(long chunk, DoorWallColumn column) {
        return backedDoorWalls.getOrDefault(chunk, Set.of()).contains(column);
    }

    public synchronized boolean hasBackedDoorWalls(long chunk) {
        return backedDoorWalls.containsKey(chunk);
    }

    public void recordBackedDoorWalls(long chunk, Collection<DoorWallColumn> columns) {
        replaceBackedDoorWalls(chunk, ignored -> true, columns);
    }

    public synchronized void replaceBackedDoorWalls(long chunk, Predicate<DoorWallColumn> replaced,
                                                     Collection<DoorWallColumn> generated) {
        Set<DoorWallColumn> previous = backedDoorWalls.getOrDefault(chunk, Set.of());
        if (previous.isEmpty() && generated.isEmpty()) return;
        var result = new HashSet<>(previous);
        result.removeIf(replaced);
        Rect bounds = Rect.chunk(new ChunkPos(chunk));
        for (DoorWallColumn column : generated) {
            if (bounds.contains(column.x(), column.z())
                    && column.lowHeight() > Level0Constants.WALL_MIN_Y
                    && column.lowHeight() < Level0Constants.WALL_MAX_Y) result.add(column);
        }
        if (result.equals(previous)) return;
        if (result.isEmpty()) backedDoorWalls.remove(chunk);
        else backedDoorWalls.put(chunk, result);
        setDirty();
    }

    public synchronized void forgetBackedDoorWall(BlockPos pos) {
        if (pos.getY() < Level0Constants.WALL_MIN_Y || pos.getY() > Level0Constants.WALL_MAX_Y) return;
        long chunk = new ChunkPos(pos).toLong();
        var columns = backedDoorWalls.get(chunk);
        if (columns == null || !columns.removeIf(column -> column.x() == pos.getX() && column.z() == pos.getZ())) return;
        if (columns.isEmpty()) backedDoorWalls.remove(chunk);
        setDirty();
    }

    /** Read the phase without creating a record; null means the room is pristine. */
    public synchronized Integer peekPhase(String roomId) {
        RoomState rs = rooms.get(roomId);
        return rs != null ? rs.phase : null;
    }

    /** Immutable snapshot without creating a record; fields are compatible with debug callers. */
    public synchronized RoomState peekRoom(String roomId) {
        RoomState rs = rooms.get(roomId);
        return rs == null ? null : new RoomState(rs.phase, rs.nextEligible);
    }

    /**
     * Read the room phase without creating a record (0 means pristine).
     * Both world generation and regeneration use this lookup to avoid growing the save.
     */
    public synchronized int getPhaseOrZero(String roomId) {
        RoomState rs = rooms.get(roomId);
        return rs != null ? rs.phase : 0;
    }
    private long phaseRevision; // Runtime only; invalidates unfinished plans that read phases lazily.

    synchronized long phaseRevision() {
        return phaseRevision;
    }

    public synchronized void bumpRoom(String roomId, long now, RandomSource random) {
        RoomState rs = rooms.get(roomId);
        int phase = rs == null ? 0 : rs.phase;
        rooms.put(roomId, new RoomState(phase + 1, now + randomDelay(random)));
        phaseRevision++;
        setDirty();
    }

    public synchronized int getCarvedPhase(long chunkLong, String roomId) {
        Map<String, Integer> perRoom = carved.get(chunkLong);
        if (perRoom == null) {
            return 0;
        }
        return perRoom.getOrDefault(roomId, 0);
    }

    public synchronized void setCarvedPhase(long chunkLong, String roomId, int phase) {
        if (SAVE_HYGIENE_ENABLED && phase <= 0) {
            // Pristine slices default to phase 0; remove their records and any empty chunk entry.
            Map<String, Integer> perRoom = carved.get(chunkLong);
            if (perRoom != null) {
                if (perRoom.remove(roomId) == null) {
                    return;
                }
                if (perRoom.isEmpty()) {
                    carved.remove(chunkLong);
                }
                setDirty();
            }
            return;
        }
        Integer previous = carved.computeIfAbsent(chunkLong, k -> new HashMap<>()).put(roomId, phase);
        if (previous == null || previous != phase) {
            setDirty();
        }
    }

    /**
     * Delay in ticks until the next bump.
     * Exponential delay: {@code delay = min(MAX, max(MIN, -ln(1-U)/lambda))}.
     * The default lambda is 1/4800 (mean ~4 min, clamped to 10 s through 8 min).
     * The bound level config supplies {@code regen.lambda}. Set
     * {@code EXPONENTIAL_DELAY_ENABLED=false} for the legacy uniform 3-8 minute delay.
     */
    public static long randomDelay(RandomSource random) {
        if (!EXPONENTIAL_DELAY_ENABLED) {
            return 3600L + random.nextInt(6001);
        }
        double lambda = REGEN_LAMBDA;
        double cfgLambda = com.example.backrooms.config.BackroomsConfig.current().regenLambda;
        if (cfgLambda > 0.0 && !Double.isNaN(cfgLambda)) {
            lambda = cfgLambda;
        }
        double u = random.nextDouble();
        // At the distribution limits, 0 gives the minimum delay and values near 1 hit the cap.
        if (!(u >= 0.0 && u < 1.0)) {
            u = 0.5;
        }
        double exp = -Math.log(1.0 - u) / lambda;
        long delay = Math.round(exp);
        if (delay < REGEN_DELAY_MIN_TICKS) {
            delay = REGEN_DELAY_MIN_TICKS;
        } else if (delay > REGEN_DELAY_MAX_TICKS) {
            delay = REGEN_DELAY_MAX_TICKS;
        }
        return delay;
    }

    public synchronized void addAnchor(BlockPos pos, int radiusChunks) {
        int radius = clampAnchorRadius(radiusChunks);
        Integer previous = anchors.get(pos);
        if (previous != null && previous == radius) {
            return;
        }
        anchors.put(pos.immutable(), radius);
        rebuildFrozenCacheLocked();
        setDirty();
    }

    public synchronized void removeAnchor(BlockPos pos) {
        if (anchors.remove(pos.immutable()) == null) {
            return;
        }
        rebuildFrozenCacheLocked();
        setDirty();
    }

    public synchronized boolean hasAnchors() {
        return !anchors.isEmpty();
    }

    /** Snapshot of active anchor positions. */
    public synchronized java.util.List<BlockPos> anchorPositions() {
        return new java.util.ArrayList<>(anchors.keySet());
    }

    public synchronized java.util.List<BlockPos> anchorsIntersecting(int minX, int minZ, int maxX, int maxZ) {
        if (anchors.isEmpty()) return java.util.List.of();
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        for (Map.Entry<BlockPos, Integer> entry : anchors.entrySet()) {
            var pos = entry.getKey();
            int x = pos.getX() >> 4, z = pos.getZ() >> 4, radius = entry.getValue();
            if (x + radius >= minX && x - radius <= maxX && z + radius >= minZ && z - radius <= maxZ) {
                out.add(pos);
            }
        }
        return out;
    }

    /**
     * Snapshot of anchor positions and radii, copied under the lock.
     * On the server thread, the seclusion service checks whether a single anchor
     * covers both players' chunks.
     */
    public synchronized java.util.List<AnchorEntry> anchorEntries() {
        java.util.List<AnchorEntry> out = new java.util.ArrayList<>(anchors.size());
        for (Map.Entry<BlockPos, Integer> e : anchors.entrySet()) {
            out.add(new AnchorEntry(e.getKey().immutable(), clampAnchorRadius(e.getValue())));
        }
        return out;
    }

    /** Anchor record: block position and radius in chunks. */
    public record AnchorEntry(BlockPos pos, int radiusChunks) {
    }

    /**
     * Snapshot of anchor positions in chunk (cx, cz), copied under the lock.
     * {@code handleLoad} checks them against the live chunk.
     */
    public synchronized java.util.List<BlockPos> anchorsInChunk(int chx, int chz) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        for (BlockPos p : anchors.keySet()) {
            if ((p.getX() >> 4) == chx && (p.getZ() >> 4) == chz) {
                out.add(p);
            }
        }
        return out;
    }

    /**
     * Rebuild the frozen chunk cache under the lock once the instance is published.
     * Derive spawn bounds from grid constants: cells {@code [-S..S]} span blocks
     * {@code [minCell*CELL .. maxCell*CELL+CELL-1]}; divide by 16 with floorDiv for chunk bounds.
     */
    private void rebuildFrozenCacheLocked() {
        frozenCache.clear();
        int s = Level0Constants.SPAWN_STABLE_CELLS;
        int minBlock = -s * Level0Constants.CELL;
        int maxBlock = s * Level0Constants.CELL + Level0Constants.CELL - 1;
        int minChunk = Math.floorDiv(minBlock, 16);
        int maxChunk = Math.floorDiv(maxBlock, 16);
        for (int cx = minChunk; cx <= maxChunk; cx++) {
            for (int cz = minChunk; cz <= maxChunk; cz++) {
                frozenCache.add(ChunkPos.asLong(cx, cz));
            }
        }
        for (Map.Entry<BlockPos, Integer> e : anchors.entrySet()) {
            int acx = e.getKey().getX() >> 4;
            int acz = e.getKey().getZ() >> 4;
            int r = clampAnchorRadius(e.getValue());
            for (int cx = acx - r; cx <= acx + r; cx++) {
                for (int cz = acz - r; cz <= acz + r; cz++) {
                    frozenCache.add(ChunkPos.asLong(cx, cz));
                }
            }
        }
    }

    /** Whether the chunk is frozen by an anchor or the spawn area. */
    public synchronized boolean isChunkAnchored(long chunkLong) {
        if (FROZEN_CACHE_ENABLED) {
            return frozenCache.contains(chunkLong);
        }
        int cx = ChunkPos.getX(chunkLong);
        int cz = ChunkPos.getZ(chunkLong);
        // Spawn: cells -1..1 -> blocks -32..63 -> chunks -2..3
        if (cx >= -2 && cx <= 3 && cz >= -2 && cz <= 3) {
            return true;
        }
        return isCoveredByAnchor(cx, cz);
    }

    /** Real anchor coverage only; the stable spawn area does not count. */
    public synchronized boolean isChunkCoveredByRealityAnchor(long chunkLong) {
        return isCoveredByAnchor(ChunkPos.getX(chunkLong), ChunkPos.getZ(chunkLong));
    }

    private boolean isCoveredByAnchor(int cx, int cz) {
        for (Map.Entry<BlockPos, Integer> e : anchors.entrySet()) {
            int acx = e.getKey().getX() >> 4;
            int acz = e.getKey().getZ() >> 4;
            int r = clampAnchorRadius(e.getValue());
            if (Math.abs(cx - acx) <= r && Math.abs(cz - acz) <= r) {
                return true;
            }
        }
        return false;
    }
}

package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.PrefabRooms;
import net.minecraft.core.Vec3i;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static com.example.backrooms.world.gen.level0.Level0Constants.CELL;
import static com.example.backrooms.world.gen.level0.Level0Constants.SPAWN_STABLE_CELLS;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.centeredPrefabFootprint;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.resolvePrefabCell;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.resolvePrefabEntry;
import static com.example.backrooms.world.gen.level0.Level0Prefabs.rotatedSize;
import static com.example.backrooms.world.gen.level0.Level0Seeds.mixSeed;

public final class Level0PrefabSlices {
    public static final int WRITE_MARGIN = 2;
    private static final int MAX_SIZE = PrefabRooms.all().stream()
            .mapToInt(p -> Math.max(p.sizeX(), p.sizeZ())).max().orElse(0);
    private static final ThreadLocal<Level0PrefabSlices> ACTIVE = new ThreadLocal<>();

    public record Owner(int x, int z) {
        public String id() {
            return Level0Layout.roomId(x, z);
        }
    }

    public record Rect(int x0, int z0, int x1, int z1) {
        public static Rect chunk(ChunkPos pos) {
            return new Rect(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX() + 1, pos.getMaxBlockZ() + 1);
        }

        public static Rect cell(Owner owner) {
            return new Rect(owner.x * CELL, owner.z * CELL, (owner.x + 1) * CELL, (owner.z + 1) * CELL);
        }

        public Rect expanded(int margin) {
            return new Rect(x0 - margin, z0 - margin, x1 + margin, z1 + margin);
        }

        public boolean intersects(Rect other) {
            return x0 < other.x1 && other.x0 < x1 && z0 < other.z1 && other.z0 < z1;
        }

        public Rect intersection(Rect other) {
            return new Rect(Math.max(x0, other.x0), Math.max(z0, other.z0),
                    Math.min(x1, other.x1), Math.min(z1, other.z1));
        }

        public Rect union(Rect other) {
            return new Rect(Math.min(x0, other.x0), Math.min(z0, other.z0),
                    Math.max(x1, other.x1), Math.max(z1, other.z1));
        }

        public boolean contains(int x, int z) {
            return x >= x0 && x < x1 && z >= z0 && z < z1;
        }

        public int[] bounds() {
            return new int[]{x0, z0, x1, z1};
        }

        private int area() {
            return (x1 - x0) * (z1 - z0);
        }
    }

    public record Slice(Owner owner, int phase, PrefabRooms.Prefab prefab, Rotation rotation,
                        Rect footprint, boolean paletteSwap) {
        public Rect writes() {
            return footprint.expanded(WRITE_MARGIN);
        }
    }

    private final long seed;
    private final Function<String, Integer> phases;
    private final Predicate<PrefabRooms.Prefab> templateReady;
    private final Predicate<Slice> opensBottomShaft;
    private final Map<Owner, Optional<Slice>> candidates = new HashMap<>();
    private final Map<Owner, Optional<Slice>> accepted = new HashMap<>();
    private final Map<PrefabRooms.Prefab, Boolean> templates = new HashMap<>();
    private Rect maskedChunk;
    private final Slice[] mask = new Slice[16 * 16];
    private Owner connector;

    public Level0PrefabSlices(long seed, Function<String, Integer> phases,
                              Predicate<PrefabRooms.Prefab> templateReady) {
        this(seed, phases, templateReady, ignored -> false);
    }

    public Level0PrefabSlices(long seed, Function<String, Integer> phases,
                              Predicate<PrefabRooms.Prefab> templateReady, Predicate<Slice> opensBottomShaft) {
        this.seed = seed;
        this.phases = phases;
        this.templateReady = templateReady;
        this.opensBottomShaft = opensBottomShaft;
    }

    public static Level0PrefabSlices active(long seed) {
        Level0PrefabSlices plan = ACTIVE.get();
        return plan != null && plan.seed == seed ? plan : null;
    }

    public void run(Runnable task) {
        call(() -> {
            task.run();
            return null;
        });
    }

    public <T> T call(Supplier<T> task) {
        Level0PrefabSlices previous = ACTIVE.get();
        if (previous == this) return task.get();
        maskedChunk = null;
        connector = null;
        ACTIVE.set(this);
        try {
            return task.get();
        } finally {
            if (previous == null) {
                ACTIVE.remove();
            } else {
                ACTIVE.set(previous);
            }
        }
    }

    /** Maximum sideways reach beyond the owner's cell, including the clear/casing margin. */
    public static int reach() {
        int size = cfg().prefabFootprintAnchor ? Math.min(MAX_SIZE, cfg().prefabMaxFootprint) : MAX_SIZE;
        return Math.max(0, (size - CELL + 1) / 2) + WRITE_MARGIN;
    }

    public List<Slice> intersecting(Rect rect) {
        List<Slice> result = new ArrayList<>();
        for (Owner owner : possibleOwners(rect)) {
            Slice slice = accepted(owner.x, owner.z);
            if (slice != null && slice.writes().intersects(rect)) {
                result.add(slice);
            }
        }
        return result;
    }

    public Map<Owner, Level0PrefabSliceStamp> stamps(Rect chunk) {
        Map<Owner, Level0PrefabSliceStamp> result = new HashMap<>();
        for (Slice slice : intersecting(chunk)) {
            result.put(slice.owner, Level0PrefabSliceStamp.of(seed, slice, opensBottomShaft));
        }
        return result;
    }

    public int phase(Owner owner) {
        return phases.apply(owner.id());
    }

    public static List<Owner> possibleOwners(Rect rect) {
        Rect search = rect.expanded(reach());
        List<Owner> result = new ArrayList<>();
        for (int x = Math.floorDiv(search.x0, CELL); x <= Math.floorDiv(search.x1 - 1, CELL); x++) {
            for (int z = Math.floorDiv(search.z0, CELL); z <= Math.floorDiv(search.z1 - 1, CELL); z++) {
                result.add(new Owner(x, z));
            }
        }
        return result;
    }

    public Slice accepted(int x, int z) {
        return accepted.computeIfAbsent(new Owner(x, z), this::accept).orElse(null);
    }

    public Slice raw(Owner owner) {
        return candidates.computeIfAbsent(owner, this::candidate).orElse(null);
    }

    private Optional<Slice> accept(Owner owner) {
        Optional<Slice> candidate = candidates.computeIfAbsent(owner, this::candidate);
        if (candidate.isEmpty()) {
            return candidate;
        }
        Slice slice = candidate.get();
        // Compare raw claims, not provisional winners: the decision has a bounded neighborhood.
        for (Owner other : possibleOwners(slice.writes())) {
            if (!owner.equals(other)) {
                Slice rival = candidates.computeIfAbsent(other, this::candidate).orElse(null);
                if (rival != null && outranks(rival, slice) && rival.writes().intersects(slice.writes())) {
                    return Optional.empty();
                }
            }
        }
        return candidate;
    }

    private static boolean outranks(Slice a, Slice b) {
        int area = Integer.compare(a.footprint.area(), b.footprint.area());
        return area > 0 || (area == 0 && (a.owner.x < b.owner.x
                || (a.owner.x == b.owner.x && a.owner.z < b.owner.z)));
    }

    private Optional<Slice> candidate(Owner owner) {
        if (Level0Layout.isSpawnCell(owner.x, owner.z)) {
            return Optional.empty();
        }
        int phase = phases.apply(owner.id());
        RandomSource rng = RandomSource.create(mixSeed(seed, owner.x, owner.z, phase));
        float roll = rng.nextFloat();
        PrefabRooms.Prefab prefab = resolvePrefabCell(seed, owner.x, owner.z, phase, roll).orElse(null);
        if (prefab == null) {
            return Optional.empty();
        }
        boolean b0 = rng.nextBoolean();
        Rotation rotation = cfg().prefabNewChance
                ? PrefabRooms.rotationFromBits(b0, rng.nextBoolean()) : PrefabRooms.rotationLegacy(b0);
        Vec3i size = rotatedSize(prefab, rotation);
        if (Level0PrefabPlace.isPrefabOvercap(prefab, size)) {
            return Optional.empty();
        }
        int[] f = centeredPrefabFootprint(owner.x * CELL, owner.z * CELL, size);
        boolean palette = cfg().prefabNewChance
                ? resolvePrefabEntry(seed, owner.x, owner.z, phase, roll).map(e -> e.palette).orElse(true)
                : true;
        Slice slice = new Slice(owner, phase, prefab, rotation, new Rect(f[0], f[1], f[2], f[3]), palette);
        Rect spawn = new Rect(-SPAWN_STABLE_CELLS * CELL, -SPAWN_STABLE_CELLS * CELL,
                (SPAWN_STABLE_CELLS + 1) * CELL, (SPAWN_STABLE_CELLS + 1) * CELL);
        return slice.writes().intersects(spawn) || !templates.computeIfAbsent(prefab, templateReady::test)
                ? Optional.empty() : Optional.of(slice);
    }

    public void protect(Rect chunk, List<Slice> slices) {
        maskedChunk = chunk;
        Arrays.fill(mask, null);
        for (Slice slice : slices) {
            Rect f = slice.footprint;
            for (int x = Math.max(chunk.x0, f.x0); x < Math.min(chunk.x1, f.x1); x++) {
                for (int z = Math.max(chunk.z0, f.z0); z < Math.min(chunk.z1, f.z1); z++) {
                    mask[(x - chunk.x0) * 16 + (z - chunk.z0)] = slice;
                }
            }
        }
    }

    public void connectorFor(int x, int z) {
        connector = new Owner(x, z);
    }

    public void endConnectors() {
        connector = null;
    }

    static boolean permitsConnector(List<Slice> slices, Owner connector, int x, int z) {
        for (Slice slice : slices) {
            if (slice.footprint.contains(x, z)) return slice.owner.equals(connector);
        }
        return true;
    }

    public static boolean permitsWrite(int x, int z) {
        Level0PrefabSlices plan = ACTIVE.get();
        if (plan == null || plan.maskedChunk == null || !plan.maskedChunk.contains(x, z)) {
            return true;
        }
        Rect c = plan.maskedChunk;
        Slice slice = plan.mask[(x - c.x0) * 16 + (z - c.z0)];
        return slice == null || slice.owner.equals(plan.connector);
    }
}

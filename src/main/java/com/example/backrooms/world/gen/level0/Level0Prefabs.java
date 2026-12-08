package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.PrefabRooms;
import com.example.backrooms.world.level0.Level0Log;
import net.minecraft.core.Vec3i;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static com.example.backrooms.world.gen.level0.Level0Constants.*;
import static com.example.backrooms.world.gen.level0.Level0GenCtx.cfg;
import static com.example.backrooms.world.gen.level0.Level0Seeds.*;

/**
 * Level 0 prefab planning: selection, dimensions, and footprints.
 * Runtime geometry consults the active slice plan; seed-only helpers also
 * support offline planning and historical slice recovery.
 */
public final class Level0Prefabs {
    /**
     * Does the cell contain a prefab (a unique room)? Uses the same first nextFloat
     * as roomRectOf/carveCell. Spawn is not a prefab, so connectors may extend toward it.
     */
    public static boolean isPrefabCell(long worldSeed, int ocx, int ocz, int phase) {
        Level0PrefabSlices slices = Level0PrefabSlices.active(worldSeed);
        if (slices != null) {
            return slices.accepted(ocx, ocz) != null;
        }
        return effectivePrefabOf(worldSeed, ocx, ocz, phase).isPresent();
    }

    /**
     * Select a prefab with the OVERCAP check, without looking for the template on disk.
     * OVERCAP (rotated size &gt; maxFootprint) returns empty: treat the cell as
     * procedural, like the carveCell fallback. A fresh RandomSource leaves the
     * carveCell stream untouched. The cap comes from the config.
     */
    public static Optional<PrefabRooms.Prefab> effectivePrefabOf(long worldSeed, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return Optional.empty();
        }
        RandomSource r = RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase));
        float f = r.nextFloat();
        Optional<PrefabRooms.Prefab> opt = resolvePrefabCell(worldSeed, ccx, ccz, phase, f);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        boolean b0 = r.nextBoolean();
        Rotation rot = cfg().prefabNewChance
                ? PrefabRooms.rotationFromBits(b0, r.nextBoolean())
                : PrefabRooms.rotationLegacy(b0);
        if (cfg().prefabFootprintAnchor) {
            Vec3i size = rotatedSize(opt.get(), rot);
            if (size.getX() > cfg().prefabMaxFootprint || size.getZ() > cfg().prefabMaxFootprint) {
                return Optional.empty(); // OVERCAP: use a procedural room; carveCell warns.
            }
        }
        return opt;
    }

    /** OVERCAP check for calculations without an RNG stream (height/depth/lift/low). */
    private static boolean isOvercapCell(long worldSeed, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return false;
        }
        if (!cfg().prefabFootprintAnchor) {
            return false; // Like isPrefabOvercap: no anchor, no cap.
        }
        return effectivePrefabOf(worldSeed, ccx, ccz, phase).isEmpty()
                && resolvePrefabCell(worldSeed, ccx, ccz, phase,
                        firstFloatOf(worldSeed, ccx, ccz, phase)).isPresent();
    }

    /**
     * Gate on {@code f < chance}, roll rarity in a forked stream, then pick uniformly
     * from the manifest. Empty rarity, f_zero, unknown ID, or disallowed tall fall back
     * to a procedural room. The main RNG stays in sync: carveCell always consumes
     * float + b0, and b1 only for a selected prefab. newChance=false keeps legacy selection.
     */
    public static Optional<PrefabRooms.Prefab> resolvePrefabCell(long worldSeed, int ccx, int ccz, int phase, float f) {
        if (!cfg().prefabNewChance) {
            return PrefabRooms.resolveLegacy(f);
        }
        Optional<com.example.backrooms.config.StructureEntry> se =
                resolvePrefabEntry(worldSeed, ccx, ccz, phase, f);
        if (se.isEmpty()) {
            return Optional.empty();
        }
        Optional<PrefabRooms.Prefab> p = PrefabRooms.byShortId(se.get().id);
        if (p.isEmpty()) {
            return Optional.empty(); // Unknown ID; config loading already warned.
        }
        if (p.get().tall() && !cfg().prefabTallShaft) {
            return Optional.empty();
        }
        return p;
    }

    /**
     * Resolve the cell to a manifest entry. Registry dimensions and the tall gate
     * are handled by {@link #resolvePrefabCell}. Public for the command package:
     * debug uses the rarity token, and locate uses the entry.
     */
    public static Optional<com.example.backrooms.config.StructureEntry> resolvePrefabEntry(
            long worldSeed, int ccx, int ccz, int phase, float f) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return Optional.empty();
        }
        if (!cfg().prefabNewChance) {
            return Optional.empty(); // PrefabRooms.pick/resolveLegacy handle legacy separately.
        }
        if (!(f < cfg().prefabChance)) {
            return Optional.empty();
        }
        RandomSource fork = RandomSource.create(mixSeed(worldSeed, ccx, ccz, PREFAB_ROLL_SALT + phase));
        com.example.backrooms.config.PrefabRarity rarity = rollRarity(fork);
        if (rarity == com.example.backrooms.config.PrefabRarity.F_ZERO) {
            return Optional.empty();
        }
        java.util.List<com.example.backrooms.config.StructureEntry> cands =
                com.example.backrooms.config.BackroomsConfig.currentManifest().enabledWithRarity(rarity);
        if (cands.isEmpty()) {
            return Optional.empty(); // Empty rarity: use a procedural room without rerolling.
        }
        return Optional.of(cands.get(fork.nextInt(cands.size())));
    }

    /** Roll rarity with a forked RNG and cumulative weights in enum order. */
    private static com.example.backrooms.config.PrefabRarity rollRarity(RandomSource fork) {
        float u = fork.nextFloat();
        double acc = 0.0;
        for (com.example.backrooms.config.PrefabRarity r : com.example.backrooms.config.PrefabRarity.values()) {
            acc += com.example.backrooms.config.BackroomsConfig.rarityWeight(r);
            if (u < acc) {
                return r;
            }
        }
        return com.example.backrooms.config.PrefabRarity.F_COMMON; // Guard against floating-point rounding.
    }

    /** Warn about invalid heights once per ID. */
    private static final java.util.Set<String> HEIGHT_WARNED =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * Returns {H, sizeY}, or null if no prefab is planned.
     * H is entry.height or sizeY, clamped to [sizeY, PREFAB_MAX_HEIGHT] with a warning per ID.
     */
    public static int[] heightPartsOf(long worldSeed, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return null;
        }
        // OVERCAP: procedural room, so there is no extra height to clear.
        if (isOvercapCell(worldSeed, ccx, ccz, phase)) {
            return null;
        }
        float f = RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase)).nextFloat();
        if (!cfg().prefabNewChance) {
            Optional<PrefabRooms.Prefab> legacy = PrefabRooms.resolveLegacy(f);
            return legacy.map(p -> new int[]{p.sizeY(), p.sizeY()}).orElse(null);
        }
        Optional<com.example.backrooms.config.StructureEntry> se =
                resolvePrefabEntry(worldSeed, ccx, ccz, phase, f);
        if (se.isEmpty()) {
            return null;
        }
        Optional<PrefabRooms.Prefab> p = PrefabRooms.byShortId(se.get().id);
        if (p.isEmpty()) {
            return null;
        }
        if (p.get().tall() && !cfg().prefabTallShaft) {
            return null;
        }
        int sizeY = p.get().sizeY();
        Integer declared = se.get().height;
        int h = declared != null ? declared : sizeY;
        if (h < sizeY || h > PREFAB_MAX_HEIGHT) {
            if (HEIGHT_WARNED.add(se.get().id)) {
                Level0Log.warn("prefab {} height {} out of [{}, {}]: clamped",
                        se.get().id, h, sizeY, PREFAB_MAX_HEIGHT);
            }
            h = Math.min(Math.max(h, sizeY), PREFAB_MAX_HEIGHT);
        }
        return new int[]{h, sizeY};
    }

    /** Warn about depth and incompatible hole+depth once per ID and reason. */
    private static final java.util.Set<String> DEPTH_WARNED =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * Warn once about hole+depth: the pit shaft would cut through the deep interior.
     */
    public static void warnHoleDepth(String entryId) {
        if (DEPTH_WARNED.add(entryId + ":hole+depth")) {
            Level0Log.warn("prefab {} has hole+depth: void shaft pierces deep interior", entryId);
        }
    }

    /** Depth in [0, PREFAB_MAX_DEPTH]; deepShaft=false ignores it without shifting the RNG. */
    public static int depthPartsOf(long worldSeed, int ccx, int ccz, int phase) {
        if (!cfg().prefabDeepShaft) {
            return 0; // Kill switch: ignore depth and place at floor level.
        }
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return 0;
        }
        // OVERCAP: use a procedural room.
        if (isOvercapCell(worldSeed, ccx, ccz, phase)) {
            return 0;
        }
        float f = RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase)).nextFloat();
        if (!cfg().prefabNewChance) {
            return 0; // The legacy branch has no depth.
        }
        Optional<com.example.backrooms.config.StructureEntry> se =
                resolvePrefabEntry(worldSeed, ccx, ccz, phase, f);
        if (se.isEmpty() || se.get().depth == null) {
            return 0;
        }
        if (PrefabRooms.byShortId(se.get().id).isEmpty()) {
            return 0;
        }
        int d = se.get().depth;
        if (d > PREFAB_MAX_DEPTH) {
            if (DEPTH_WARNED.add(se.get().id)) {
                Level0Log.warn("prefab {} depth {} out of [0, {}]: clamped",
                        se.get().id, d, PREFAB_MAX_DEPTH);
            }
            d = PREFAB_MAX_DEPTH;
        }
        return Math.max(0, d);
    }

    /** Warn about out-of-range lift once per ID. */
    private static final java.util.Set<String> LIFT_WARNED =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * Offset the NBT after applying depth: origin = FLOOR_Y-D+lift. Negative lift lowers it.
     * Clamp to keep origin ≥ 2 and FLOOR_Y+H+1+lift ≤ 255; warn once per ID.
     * The main RNG stream is unchanged.
     */
    public static int liftPartsOf(long worldSeed, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return 0;
        }
        // OVERCAP: use a procedural room.
        if (isOvercapCell(worldSeed, ccx, ccz, phase)) {
            return 0;
        }
        float f = RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase)).nextFloat();
        if (!cfg().prefabNewChance) {
            return 0; // The legacy branch has no lift.
        }
        Optional<com.example.backrooms.config.StructureEntry> se =
                resolvePrefabEntry(worldSeed, ccx, ccz, phase, f);
        if (se.isEmpty() || se.get().lift == null) {
            return 0;
        }
        Optional<PrefabRooms.Prefab> p = PrefabRooms.byShortId(se.get().id);
        if (p.isEmpty()) {
            return 0;
        }
        int raw = se.get().lift;
        if (raw == 0) {
            return 0;
        }
        // Bounds for the current cell's D/H, using their already clamped values.
        int d = depthPartsOf(worldSeed, ccx, ccz, phase);
        int[] hp = heightPartsOf(worldSeed, ccx, ccz, phase);
        int h = hp != null ? hp[0] : p.get().sizeY();
        int minLift = PREFAB_MIN_ORIGIN_Y - (FLOOR_Y - d);
        int maxLift = PREFAB_MAX_TOP_Y - (FLOOR_Y + h + 1);
        if (raw < minLift || raw > maxLift) {
            if (LIFT_WARNED.add(se.get().id)) {
                Level0Log.warn("prefab {} lift {} out of [{}, {}]: clamped",
                        se.get().id, raw, minLift, maxLift);
            }
            raw = Math.min(Math.max(raw, minLift), maxLift);
        }
        return raw;
    }

    /**
     * Lower phase bound for resync and reveal, mirroring yTop (see resetAndRecarve).
     * Procedural/spawn: FLOOR_Y (no need to go below the floor).
     * Hole: BOTTOM_CAP_Y (shaft reaches the void regardless of depth/lift).
     * Deep: FLOOR-D-2+lift (the lower shell cap moves with the NBT).
     * Sunken with no depth (lift&lt;0): FLOOR+lift-2 to also send the part below the floor.
     */
    public static int prefabLowYOf(long worldSeed, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return FLOOR_Y;
        }
        // OVERCAP: procedural room, so yBot=FLOOR.
        if (isOvercapCell(worldSeed, ccx, ccz, phase)) {
            return FLOOR_Y;
        }
        float f = firstFloatOf(worldSeed, ccx, ccz, phase);
        Optional<PrefabRooms.Prefab> opt = resolvePrefabCell(worldSeed, ccx, ccz, phase, f);
        if (opt.isEmpty()) {
            return FLOOR_Y;
        }
        if (opt.get().hole()) {
            return BOTTOM_CAP_Y;
        }
        int d = depthPartsOf(worldSeed, ccx, ccz, phase);
        int lift = liftPartsOf(worldSeed, ccx, ccz, phase);
        if (d > 0) {
            return FLOOR_Y - d - 2 + lift;
        }
        return lift < 0 ? FLOOR_Y + lift - 2 : FLOOR_Y;
    }

    /**
     * Effective prefab height H in blocks (declared height or registry sizeY);
     * -1 for a procedural room. Uses only the manifest and registry, not templates,
     * so guards and regen can use it.
     */
    public static int prefabHeightOf(long worldSeed, int ccx, int ccz, int phase) {
        int[] parts = heightPartsOf(worldSeed, ccx, ccz, phase);
        return parts != null ? parts[0] : -1;
    }

    /**
     * The part of H above the NBT height (0 behaves as if no height were declared).
     * E &gt; 0 enables upper clearing, shell, and ceiling.
     */
    public static int prefabExtraOf(long worldSeed, int ccx, int ccz, int phase) {
        int[] parts = heightPartsOf(worldSeed, ccx, ccz, phase);
        return parts != null ? Math.max(0, parts[0] - parts[1]) : 0;
    }

    /**
     * Prefab top (reality failure cap): FLOOR_Y + H + 1 + lift.
     * CAP_Y is 37 at H=5; tall_hall reaches 76 at H=44. -1 means procedural.
     * Regen uses this to clear and resync above CAP_Y.
     */
    public static int prefabTopYOf(long worldSeed, int ccx, int ccz, int phase) {
        int h = prefabHeightOf(worldSeed, ccx, ccz, phase);
        if (h < 0) {
            return -1;
        }
        return FLOOR_Y + h + 1 + liftPartsOf(worldSeed, ccx, ccz, phase);
    }

    /**
     * Does the cell contain a tall prefab? Lighting comes only from NBT:
     * grid lamps are suppressed, and the engine creates BEs.
     */
    public static boolean isTallPrefabCell(long worldSeed, int ccx, int ccz, int phase) {
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return false;
        }
        float f = firstFloatOf(worldSeed, ccx, ccz, phase);
        Optional<PrefabRooms.Prefab> opt = resolvePrefabCell(worldSeed, ccx, ccz, phase, f);
        // OVERCAP: procedural room, so keep grid lamps.
        return opt.isPresent() && opt.get().tall() && !isOvercapCell(worldSeed, ccx, ccz, phase);
    }

    /**
     * Cell footprint if grid lamps are excluded (tall prefab or explicit height
     * with E &gt; 0), otherwise null. The caller (placeLamps) scans 3x3 cells around the chunk.
     */
    public static int[] prefabShellOf(long worldSeed, int ccx, int ccz, int phase) {
        if (!cfg().prefabTallShaft) {
            return null;
        }
        if (isTallPrefabCell(worldSeed, ccx, ccz, phase)
                || prefabExtraOf(worldSeed, ccx, ccz, phase) > 0) {
            return prefabFootprintOf(worldSeed, ccx, ccz, phase);
        }
        return null;
    }

    /**
     * Planned prefab footprint [fx0,fz0,fx1,fz1) in world coordinates with
     * exclusive ends, or null for a non-prefab cell. Center the rotated registry
     * size in the cell (RNG matches carveCell: float + b0 and conditional b1).
     * Returns null if the size exceeds cfg().prefabMaxFootprint.
     */
    public static int[] prefabFootprintOf(long worldSeed, int ccx, int ccz, int phase) {
        Level0PrefabSlices slices = Level0PrefabSlices.active(worldSeed);
        if (slices != null) {
            Level0PrefabSlices.Slice slice = slices.accepted(ccx, ccz);
            return slice == null ? null : slice.footprint().bounds();
        }
        if (Level0Layout.isSpawnCell(ccx, ccz)) {
            return null;
        }
        RandomSource r = RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase));
        float f = r.nextFloat();
        java.util.Optional<PrefabRooms.Prefab> opt = resolvePrefabCell(worldSeed, ccx, ccz, phase, f);
        if (opt.isEmpty()) {
            return null;
        }
        PrefabRooms.Prefab p = opt.get();
        boolean b0 = r.nextBoolean();
        Rotation rot = cfg().prefabNewChance
                ? PrefabRooms.rotationFromBits(b0, r.nextBoolean())
                : PrefabRooms.rotationLegacy(b0);
        Vec3i size = rotatedSize(p, rot);
        if (size.getX() > cfg().prefabMaxFootprint || size.getZ() > cfg().prefabMaxFootprint) {
            return null; // OVERCAP: warn in carveCell, not on this hot path.
        }
        return centeredPrefabFootprint(ccx * CELL, ccz * CELL, size);
    }

    public static int[] centeredPrefabFootprint(int baseX, int baseZ, Vec3i rotatedSize) {
        int width = rotatedSize.getX();
        int depth = rotatedSize.getZ();
        int x0 = baseX + (CELL - width) / 2;
        int z0 = baseZ + (CELL - depth) / 2;
        return new int[]{x0, z0, x0 + width, z0 + depth};
    }

    /**
     * Prefab footprint covering block (wx,wz), or null. Scan cells within
     * cfg().prefabCoverRadius so neighbors see the claimed area of large prefabs
     * deterministically, without storage. Live carving uses the physical claim plan.
     */
    public static int[] coveringFootprint(long worldSeed, int wx, int wz,
                                    java.util.function.Function<String, Integer> phaseForRoom) {
        Level0PrefabSlices slices = Level0PrefabSlices.active(worldSeed);
        if (slices != null) {
            for (var slice : slices.intersecting(new Level0PrefabSlices.Rect(wx, wz, wx + 1, wz + 1))) {
                if (slice.footprint().contains(wx, wz)) {
                    return slice.footprint().bounds();
                }
            }
            return null;
        }
        int ccx = Math.floorDiv(wx, CELL);
        int ccz = Math.floorDiv(wz, CELL);
        for (int ox = ccx - cfg().prefabCoverRadius; ox <= ccx + cfg().prefabCoverRadius; ox++) {
            for (int oz = ccz - cfg().prefabCoverRadius; oz <= ccz + cfg().prefabCoverRadius; oz++) {
                int[] fp = prefabFootprintOf(worldSeed, ox, oz,
                        phaseForRoom.apply(Level0Layout.roomId(ox, oz)));
                if (fp != null && wx >= fp[0] && wx < fp[2] && wz >= fp[1] && wz < fp[3]) {
                    return fp;
                }
            }
        }
        return null;
    }

    /**
     * All footprints intersecting the inclusive rectangle [x0,z0,x1,z1].
     * For clipping and snapping halls: large prefabs (&gt;32) extend into neighbors
     * where isPrefabCell is false. Scan with a coverRadius margin because a footprint
     * can start outside the rectangle and overlap it.
     */
    public static java.util.List<int[]> alienFootprints(long worldSeed,
                                                 int x0, int z0, int x1, int z1,
                                                 java.util.function.Function<String, Integer> phaseForRoom) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        Level0PrefabSlices slices = Level0PrefabSlices.active(worldSeed);
        if (slices != null) {
            var rect = new Level0PrefabSlices.Rect(x0, z0, x1 + 1, z1 + 1);
            for (var slice : slices.intersecting(rect)) {
                if (slice.footprint().intersects(rect)) {
                    out.add(slice.footprint().bounds());
                }
            }
            return out;
        }
        int cr = cfg().prefabCoverRadius;
        for (int ox = Math.floorDiv(x0, CELL) - cr; ox <= Math.floorDiv(x1, CELL) + cr; ox++) {
            for (int oz = Math.floorDiv(z0, CELL) - cr; oz <= Math.floorDiv(z1, CELL) + cr; oz++) {
                int[] fp = prefabFootprintOf(worldSeed, ox, oz,
                        phaseForRoom.apply(Level0Layout.roomId(ox, oz)));
                if (fp != null && fp[0] <= x1 && x0 <= fp[2] - 1 && fp[1] <= z1 && z0 <= fp[3] - 1) {
                    out.add(fp);
                }
            }
        }
        return out;
    }

    /** Does inclusive rectangle [x0,z0,x1,z1] intersect any prefab footprint? */
    public static boolean hitsAnyFootprint(java.util.List<int[]> fps,
                                           int x0, int z0, int x1, int z1) {
        for (int[] fp : fps) {
            if (fp[0] <= x1 && x0 <= fp[2] - 1 && fp[1] <= z1 && z0 <= fp[3] - 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * Footprints intersecting the rectangle, excluding cells (ax,az) and (bx,bz)
     * because direct guards handle the current cell and its neighbor.
     * Returns an empty list without footprintAnchor.
     */
    public static java.util.List<int[]> alienFootprintsExcluding(long worldSeed,
                                                                  int x0, int z0, int x1, int z1,
                                                                  java.util.function.Function<String, Integer> phaseForRoom,
                                                                  int ax, int az, int bx, int bz) {
        if (!cfg().prefabFootprintAnchor) {
            return java.util.List.of();
        }
        java.util.List<int[]> all = alienFootprints(worldSeed, x0, z0, x1, z1, phaseForRoom);
        all.removeIf(fp -> {
            int fcx = Math.floorDiv((fp[0] + fp[2]) / 2, CELL);
            int fcz = Math.floorDiv((fp[1] + fp[3]) / 2, CELL);
            return (fcx == ax && fcz == az) || (fcx == bx && fcz == bz);
        });
        return all;
    }

    /**
     * Is the cell edge internal to a claimed footprint (no doors)?
     * Internal means a footprint from either cell crosses the shared boundary,
     * so both sides are inside one claimed footprint.
     * Always false for sizes ≤CELL; only large prefabs use this path.
     */
    public static boolean isInternalFootprintEdge(long worldSeed, int ccx, int ccz, int dir, int phase,
                                          java.util.function.Function<String, Integer> phaseForRoom) {
        if (!cfg().prefabFootprintAnchor) {
            return false;
        }
        int ncx = ccx + DIRS[dir][0];
        int ncz = ccz + DIRS[dir][1];
        int[] fpA = prefabFootprintOf(worldSeed, ccx, ccz, phase);
        if (fpA != null && footprintCrossesBorder(fpA, ccx, ccz, dir)) {
            return true;
        }
        int[] fpB = prefabFootprintOf(worldSeed, ncx, ncz,
                phaseForRoom.apply(Level0Layout.roomId(ncx, ncz)));
        return fpB != null && footprintCrossesBorder(fpB, ncx, ncz, (dir + 2) & 3);
    }

    /** Does the footprint cross the cell boundary in direction dir (0=E,1=S,2=W,3=N)? */
    private static boolean footprintCrossesBorder(int[] fp, int ccx, int ccz, int dir) {
        int bX = ccx * CELL;
        int bZ = ccz * CELL;
        return switch (dir) {
            case 0 -> fp[2] > bX + CELL;
            case 1 -> fp[3] > bZ + CELL;
            case 2 -> fp[0] < bX;
            default -> fp[1] < bZ;
        };
    }

    /**
     * Read-only plan for `debug room/geom`: `-` or
     * `id WxD rot=N [tall|-tall] [hole|-hole] rarity [dN] [lN]`.
     * Legacy omits rarity; dN requires depth>0, lN requires lift!=0.
     * RNG matches carveCell.
     */
    public static String describePrefab(long worldSeed, int ccx, int ccz, int phase) {
        var plan = Level0PrefabSlices.active(worldSeed);
        PrefabRooms.Prefab p;
        Rotation rot;
        if (plan != null) {
            var slice = plan.accepted(ccx, ccz);
            if (slice == null) return "-";
            p = slice.prefab();
            rot = slice.rotation();
            phase = slice.phase();
        } else {
            if (Level0Layout.isSpawnCell(ccx, ccz)) return "-";
            RandomSource r = RandomSource.create(mixSeed(worldSeed, ccx, ccz, phase));
            p = resolvePrefabCell(worldSeed, ccx, ccz, phase, r.nextFloat()).orElse(null);
            if (p == null) return "-";
            boolean b0 = r.nextBoolean();
            rot = cfg().prefabNewChance ? PrefabRooms.rotationFromBits(b0, r.nextBoolean())
                    : PrefabRooms.rotationLegacy(b0);
        }
        String shortId = PrefabRooms.shortId(p);
        Vec3i rotSize = rotatedSize(p, rot);
        if (plan == null && (rotSize.getX() > cfg().prefabMaxFootprint || rotSize.getZ() > cfg().prefabMaxFootprint)) {
            return "-";
        }
        StringBuilder sb = new StringBuilder(shortId);
        sb.append(' ').append(rotSize.getX()).append('x').append(rotSize.getZ());
        sb.append(" rot=").append(rotationDegrees(rot));
        sb.append(p.tall() ? " tall" : " -tall");
        sb.append(p.hole() ? " hole" : " -hole");
        var listed = cfg().prefabNewChance ? com.example.backrooms.config.BackroomsConfig.currentManifest().get(shortId) : null;
        if (listed != null) sb.append(' ').append(listed.rarity.yamlName());
        int depthHere = depthPartsOf(worldSeed, ccx, ccz, phase);
        if (depthHere > 0) {
            sb.append(" d").append(depthHere);
        }
        int liftHere = liftPartsOf(worldSeed, ccx, ccz, phase);
        if (liftHere != 0) {
            sb.append(" l").append(liftHere > 0 ? "+" + liftHere : String.valueOf(liftHere));
        }
        return sb.toString();
    }

    /** Rotation in degrees for debug output (0/90/180/270). */
    public static int rotationDegrees(Rotation rot) {
        if (rot == Rotation.CLOCKWISE_90) {
            return 90;
        }
        if (rot == Rotation.CLOCKWISE_180) {
            return 180;
        }
        if (rot == Rotation.COUNTERCLOCKWISE_90) {
            return 270;
        }
        return 0;
    }

    /**
     * Rotated prefab size (90/270 swap x/z), shared by footprint planning,
     * overcap checks, and placement.
     */
    public static Vec3i rotatedSize(PrefabRooms.Prefab prefab, Rotation rotation) {
        return rotatedSize(prefab.sizeX(), prefab.sizeY(), prefab.sizeZ(), rotation);
    }

    static Vec3i rotatedSize(Vec3i size, Rotation rotation) {
        return rotatedSize(size.getX(), size.getY(), size.getZ(), rotation);
    }

    private static Vec3i rotatedSize(int x, int y, int z, Rotation rotation) {
        if (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90) {
            return new Vec3i(z, y, x);
        }
        return new Vec3i(x, y, z);
    }

    private Level0Prefabs() {
    }
}

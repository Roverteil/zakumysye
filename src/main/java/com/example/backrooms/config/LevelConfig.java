package com.example.backrooms.config;

import java.util.Map;

/**
 * Settings for one level (config/backrooms/levels/&lt;alias&gt;/&lt;alias&gt;.yml).
 * Immutable generation settings. Java defaults preserve legacy and test harness behavior;
 * bundled YAML can tune each level differently.
 */
public class LevelConfig {
    // Operational limits for current scans, not gameplay defaults.
    static final int MAX_DOOR_MARGIN = 15; // CELL=32: bound = 32 - 2 * margin > 0
    static final int MAX_COVER_RADIUS = 4; // At most 9x9 cells around a point.
    static final int MAX_SNAP_REACH = 32; // Up to one cell beyond the hall geometry.
    static final int MAX_RESET_MARGIN = 16; // Up to one chunk on each side.
    static final int MAX_REGEN_RADIUS_CHUNKS = 16; // 8 cells: at most 17x17 candidates per player.
    // rooms.doors
    public final double extraEdgeP;
    public final double secondDoorP;
    public final double secondDoorTreeP;
    public final int doorMargin;
    public final int doorMinGap;
    public final int hallMinLen;
    public final boolean farInset;
    // rooms.prefabs
    public final boolean prefabNewChance;
    /** Overall chance to try a prefab; an empty rarity pool falls back to a code-generated room. */
    public final double prefabChance;
    public final boolean prefabClearFirst;
    public final boolean prefabAirPlace;
    public final boolean prefabFootprintAnchor;
    public final boolean prefabTallShaft;
    /** Build the lower elevator shaft and shell for prefabs with depth; false places them at floor level. */
    public final boolean prefabDeepShaft;
    public final int prefabMaxFootprint;
    public final int prefabCoverRadius;
    // rooms.halls
    public final int hallMaxExt;
    public final double hallClipP;
    public final int snapReach;
    // rooms.partitions
    public final boolean partitionsEnabled;
    public final double partSkipP;
    public final double partPairP;
    public final double partLowP;
    public final double partDecorP;
    public final double neckLowP;
    public final double neckDecorP;
    public final int partPassW;
    // rooms.columns
    public final boolean columnsEnabled;
    public final double colTriggerP;
    public final int colCrossMin;
    public final double colNextRowP;
    public final double colSameFootP;
    public final double colStopP;
    public final double colJitterP;
    public final double colDecorP;
    // lamps
    public final boolean lampSplit;
    public final double lampSteadyP;
    public final boolean lampGridJitter;
    public final boolean lampPerLampRolls;
    public final double lampCeilingP;
    public final double lampTrapP;
    public final boolean lampSpaceModes;
    public final boolean lampDebugHighP;
    public final boolean lampPinkCarpet;
    // regen
    public final int regenResetMargin;
    public final int regenPlayerNear;
    public final boolean regenReset;
    public final boolean regenResync;
    /** Skip unchanged block writes during regen; false always writes. */
    public final boolean regenSkipSame;
    /** Fill playable layers 31..37 during regen, adding deep layers 0..30 only for deep/tall resets. */
    public final boolean regenSplitMass;
    /** Resync and relight only the changed area during regen, rather than the whole chunk. */
    public final boolean regenDirtyResync;
    /** Run scheduled regen on ServerTick. */
    public final boolean regenScheduler;
    /**
     * Legacy phase bump on chunk load; false keeps only catch-up recarving.
     */
    public final boolean regenLoadBump;
    /** Scheduler attempt interval in ticks. */
    public final int regenIntervalTicks;
    /** Phase bump budget per scheduler cycle. */
    public final int regenMaxRoomsPerCycle;
    /** Candidate search radius around players, in chunks. */
    public final int regenRadiusChunks;
    /**
     * Exponential delay rate between phase bumps. Delays are clamped to [200, 9600]
     * ticks; 1/lambda is the mean before clamping.
     */
    public final double regenLambda;
    /** Check visibility at the corners and center; false checks only the center. */
    public final boolean regenSightCorners;
    /** Number of sample heights (1..2, capped at 2). */
    public final int regenSightLevels;
    /** Multiplayer seclusion for this level; false allows normal multiplayer. */
    public final boolean seclusionEnabled;
    /** Visibility and team update interval in ticks. */
    public final int seclusionIntervalTicks;
    /** Sound halo radius for hidden players, in blocks. */
    public final int seclusionSoundHalo;

    private LevelConfig(double extraEdgeP, double secondDoorP, double secondDoorTreeP,
                        int doorMargin, int doorMinGap, int hallMinLen, boolean farInset,
                        boolean prefabNewChance,
                        double prefabChance,
                        boolean prefabClearFirst, boolean prefabAirPlace,
                         boolean prefabFootprintAnchor, boolean prefabTallShaft,
                         boolean prefabDeepShaft,
                        int prefabMaxFootprint, int prefabCoverRadius,
                        int hallMaxExt, double hallClipP, int snapReach,
                        boolean partitionsEnabled,
                        double partSkipP, double partPairP, double partLowP, double partDecorP,
                        double neckLowP, double neckDecorP, int partPassW,
                        boolean columnsEnabled,
                        double colTriggerP, int colCrossMin, double colNextRowP,
                        double colSameFootP, double colStopP, double colJitterP, double colDecorP,
                        boolean lampSplit, double lampSteadyP, boolean lampGridJitter,
                        boolean lampPerLampRolls, double lampCeilingP, double lampTrapP,
                        boolean lampSpaceModes, boolean lampDebugHighP, boolean lampPinkCarpet,
                        int regenResetMargin, int regenPlayerNear, boolean regenReset, boolean regenResync,
                        boolean regenSkipSame, boolean regenSplitMass, boolean regenDirtyResync,
                        boolean regenScheduler, boolean regenLoadBump,
                        int regenIntervalTicks, int regenMaxRoomsPerCycle, int regenRadiusChunks,
                        double regenLambda, boolean regenSightCorners, int regenSightLevels,
                        boolean seclusionEnabled, int seclusionIntervalTicks, int seclusionSoundHalo) {
        this.extraEdgeP = extraEdgeP;
        this.secondDoorP = secondDoorP;
        this.secondDoorTreeP = secondDoorTreeP;
        this.doorMargin = doorMargin;
        this.doorMinGap = doorMinGap;
        this.hallMinLen = hallMinLen;
        this.farInset = farInset;
        this.prefabNewChance = prefabNewChance;
        this.prefabChance = prefabChance;
        this.prefabClearFirst = prefabClearFirst;
        this.prefabAirPlace = prefabAirPlace;
        this.prefabFootprintAnchor = prefabFootprintAnchor;
        this.prefabTallShaft = prefabTallShaft;
        this.prefabDeepShaft = prefabDeepShaft;
        this.prefabMaxFootprint = prefabMaxFootprint;
        this.prefabCoverRadius = prefabCoverRadius;
        this.hallMaxExt = hallMaxExt;
        this.hallClipP = hallClipP;
        this.snapReach = snapReach;
        this.partitionsEnabled = partitionsEnabled;
        this.partSkipP = partSkipP;
        this.partPairP = partPairP;
        this.partLowP = partLowP;
        this.partDecorP = partDecorP;
        this.neckLowP = neckLowP;
        this.neckDecorP = neckDecorP;
        this.partPassW = partPassW;
        this.columnsEnabled = columnsEnabled;
        this.colTriggerP = colTriggerP;
        this.colCrossMin = colCrossMin;
        this.colNextRowP = colNextRowP;
        this.colSameFootP = colSameFootP;
        this.colStopP = colStopP;
        this.colJitterP = colJitterP;
        this.colDecorP = colDecorP;
        this.lampSplit = lampSplit;
        this.lampSteadyP = lampSteadyP;
        this.lampGridJitter = lampGridJitter;
        this.lampPerLampRolls = lampPerLampRolls;
        this.lampCeilingP = lampCeilingP;
        this.lampTrapP = lampTrapP;
        this.lampSpaceModes = lampSpaceModes;
        this.lampDebugHighP = lampDebugHighP;
        this.lampPinkCarpet = lampPinkCarpet;
        this.regenResetMargin = regenResetMargin;
        this.regenPlayerNear = regenPlayerNear;
        this.regenReset = regenReset;
        this.regenResync = regenResync;
        this.regenSkipSame = regenSkipSame;
        this.regenSplitMass = regenSplitMass;
        this.regenDirtyResync = regenDirtyResync;
        this.regenScheduler = regenScheduler;
        this.regenLoadBump = regenLoadBump;
        this.regenIntervalTicks = regenIntervalTicks;
        this.regenMaxRoomsPerCycle = regenMaxRoomsPerCycle;
        this.regenRadiusChunks = regenRadiusChunks;
        this.regenLambda = regenLambda;
        this.regenSightCorners = regenSightCorners;
        this.regenSightLevels = regenSightLevels;
        this.seclusionEnabled = seclusionEnabled;
        this.seclusionIntervalTicks = seclusionIntervalTicks;
        this.seclusionSoundHalo = seclusionSoundHalo;
    }

    /** Legacy defaults for missing or invalid fields and for unbound callers. */
    public static LevelConfig defaults() {
        return new LevelConfig(
                0.35, 0.15, 0.10, 2, 5, 5, false,
                true, 0.08, true, true, true, true, true, 96, 3,
                12, 0.45, 6,
                true, 0.05, 0.70, 0.30, 0.50, 0.70, 0.75, 3,
                true, 0.60, 12, 0.40, 0.90, 0.15, 0.15, 0.50,
                true, 0.70, true, true, 0.02, 0.005, true, false, false,
                2, 48, true, true, true, true, true,
                true, false, 200, 3, 8, 1.0 / 4800.0, true, 2,
                false, 20, 16);
    }

    /** The visibility check supports at most two heights. */
    private static int clampSightLevels(int v, String alias) {
        if (v > 2) {
            BackroomsConfig.warn(alias + ": 'sightLevels'=" + v + " > 2 — clamped to 2");
            return 2;
        }
        return v;
    }

    /** Parse level YAML, using Java defaults for missing or invalid fields. */
    public static LevelConfig fromMap(Map<String, Object> root, String alias) {
        if (root == null) {
            root = Map.of();
        }
        Map<String, Object> rooms = BackroomsConfig.section(root, "rooms", alias);
        Map<String, Object> doors = BackroomsConfig.section(rooms, "doors", alias);
        Map<String, Object> prefabs = BackroomsConfig.section(rooms, "prefabs", alias);
        Map<String, Object> halls = BackroomsConfig.section(rooms, "halls", alias);
        Map<String, Object> parts = BackroomsConfig.section(rooms, "partitions", alias);
        Map<String, Object> cols = BackroomsConfig.section(rooms, "columns", alias);
        Map<String, Object> lamps = BackroomsConfig.section(root, "lamps", alias);
        Map<String, Object> regen = BackroomsConfig.section(root, "regen", alias);
        Map<String, Object> seclusion = BackroomsConfig.section(root, "seclusion", alias);
        LevelConfig d = defaults();
        return new LevelConfig(
                BackroomsConfig.prob(doors, "extraEdgeP", d.extraEdgeP, alias),
                BackroomsConfig.prob(doors, "secondDoorP", d.secondDoorP, alias),
                BackroomsConfig.prob(doors, "secondDoorTreeP", d.secondDoorTreeP, alias),
                BackroomsConfig.intRange(doors, "doorMargin", d.doorMargin, 0, MAX_DOOR_MARGIN, alias),
                BackroomsConfig.intMin(doors, "doorMinGap", d.doorMinGap, 1, alias),
                BackroomsConfig.intMin(doors, "hallMinLen", d.hallMinLen, 1, alias),
                BackroomsConfig.bool(doors, "farInset", d.farInset, alias),
                BackroomsConfig.bool(prefabs, "newChance", d.prefabNewChance, alias),
                BackroomsConfig.prob(prefabs, "chance", d.prefabChance, alias),
                BackroomsConfig.bool(prefabs, "clearFirst", d.prefabClearFirst, alias),
                BackroomsConfig.bool(prefabs, "airPlace", d.prefabAirPlace, alias),
                BackroomsConfig.bool(prefabs, "footprintAnchor", d.prefabFootprintAnchor, alias),
                BackroomsConfig.bool(prefabs, "tallShaft", d.prefabTallShaft, alias),
                BackroomsConfig.bool(prefabs, "deepShaft", d.prefabDeepShaft, alias),
                BackroomsConfig.intMin(prefabs, "maxFootprint", d.prefabMaxFootprint, 12, alias),
                BackroomsConfig.intRange(prefabs, "coverRadius", d.prefabCoverRadius, 1, MAX_COVER_RADIUS, alias),
                BackroomsConfig.intMin(halls, "maxExt", d.hallMaxExt, 0, alias),
                BackroomsConfig.prob(halls, "clipP", d.hallClipP, alias),
                BackroomsConfig.intRange(halls, "snapReach", d.snapReach, 0, MAX_SNAP_REACH, alias),
                BackroomsConfig.bool(parts, "enabled", d.partitionsEnabled, alias),
                BackroomsConfig.prob(parts, "skipP", d.partSkipP, alias),
                BackroomsConfig.prob(parts, "pairP", d.partPairP, alias),
                BackroomsConfig.prob(parts, "lowP", d.partLowP, alias),
                BackroomsConfig.prob(parts, "decorP", d.partDecorP, alias),
                BackroomsConfig.prob(parts, "neckLowP", d.neckLowP, alias),
                BackroomsConfig.prob(parts, "neckDecorP", d.neckDecorP, alias),
                BackroomsConfig.intMin(parts, "passW", d.partPassW, 1, alias),
                BackroomsConfig.bool(cols, "enabled", d.columnsEnabled, alias),
                BackroomsConfig.prob(cols, "triggerP", d.colTriggerP, alias),
                BackroomsConfig.intMin(cols, "crossMin", d.colCrossMin, 1, alias),
                BackroomsConfig.prob(cols, "nextRowP", d.colNextRowP, alias),
                BackroomsConfig.prob(cols, "sameFootP", d.colSameFootP, alias),
                BackroomsConfig.prob(cols, "stopP", d.colStopP, alias),
                BackroomsConfig.prob(cols, "jitterP", d.colJitterP, alias),
                BackroomsConfig.prob(cols, "decorP", d.colDecorP, alias),
                BackroomsConfig.bool(lamps, "split", d.lampSplit, alias),
                BackroomsConfig.prob(lamps, "steadyP", d.lampSteadyP, alias),
                BackroomsConfig.bool(lamps, "gridJitter", d.lampGridJitter, alias),
                BackroomsConfig.bool(lamps, "perLampRolls", d.lampPerLampRolls, alias),
                BackroomsConfig.prob(lamps, "ceilingP", d.lampCeilingP, alias),
                BackroomsConfig.prob(lamps, "trapP", d.lampTrapP, alias),
                BackroomsConfig.bool(lamps, "spaceModes", d.lampSpaceModes, alias),
                BackroomsConfig.bool(lamps, "debugHighP", d.lampDebugHighP, alias),
                BackroomsConfig.bool(lamps, "pinkCarpet", d.lampPinkCarpet, alias),
                BackroomsConfig.intRange(regen, "resetMargin", d.regenResetMargin, 0, MAX_RESET_MARGIN, alias),
                BackroomsConfig.intMin(regen, "playerNear", d.regenPlayerNear, 0, alias),
                BackroomsConfig.bool(regen, "reset", d.regenReset, alias),
                BackroomsConfig.bool(regen, "resync", d.regenResync, alias),
                BackroomsConfig.bool(regen, "skipSame", d.regenSkipSame, alias),
                BackroomsConfig.bool(regen, "splitMass", d.regenSplitMass, alias),
                BackroomsConfig.bool(regen, "dirtyResync", d.regenDirtyResync, alias),
                BackroomsConfig.bool(regen, "scheduler", d.regenScheduler, alias),
                BackroomsConfig.bool(regen, "loadBump", d.regenLoadBump, alias),
                BackroomsConfig.intMin(regen, "intervalTicks", d.regenIntervalTicks, 20, alias),
                BackroomsConfig.intMin(regen, "maxRoomsPerCycle", d.regenMaxRoomsPerCycle, 1, alias),
                BackroomsConfig.intRange(regen, "radiusChunks", d.regenRadiusChunks, 1, MAX_REGEN_RADIUS_CHUNKS, alias),
                BackroomsConfig.doubleRange(regen, "lambda", d.regenLambda, 1e-6, 1.0, alias),
                BackroomsConfig.bool(regen, "sightCorners", d.regenSightCorners, alias),
                clampSightLevels(BackroomsConfig.intMin(regen, "sightLevels", d.regenSightLevels, 1, alias),
                        alias),
                BackroomsConfig.bool(seclusion, "enabled", d.seclusionEnabled, alias),
                BackroomsConfig.intMin(seclusion, "intervalTicks", d.seclusionIntervalTicks, 1, alias),
                BackroomsConfig.intMin(seclusion, "soundHalo", d.seclusionSoundHalo, 0, alias));
    }
}

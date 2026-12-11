package com.example.backrooms.config;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

/** Executed only by ConfigRegressionMain in its isolated, platform-adapted classloader. */
public final class ConfigRegressionCases {
    private static int checks;

    private ConfigRegressionCases() { }

    public static void run(Path project, Path scratch) throws Exception {
        parser();
        numbers();
        bounds();
        inheritance();
        defaults(project);
        bindings();
        loading(scratch);
        emptyManifestInit(scratch);
        System.out.println("ConfigRegressionCases: " + checks + " checks passed");
    }

    private static void parser() {
        List<String> warnings = new ArrayList<>();
        Map<String, Object> parsed = YamlMini.read("""
                \uFEFF# first comment
                rooms:
                  doors:
                    doorMargin: 2 # comment
                enabled: FALSE
                name: "hash # and colon: stay"
                single: 'it''s fine'
                legacy: 'it\\'s fine'
                escaped: "a\\nb\\tc\\\\d\\\"e"
                nil: ~
                """, "parser", warnings::add);
        equal(false, parsed.get("enabled"), "bool");
        equal(2L, map(map(parsed, "rooms"), "doors").get("doorMargin"), "nested map");
        equal("hash # and colon: stay", parsed.get("name"), "quoted punctuation");
        equal("it's fine", parsed.get("single"), "doubled single quote");
        equal("it's fine", parsed.get("legacy"), "legacy backslash quote");
        equal("a\nb\tc\\d\"e", parsed.get("escaped"), "escapes");
        check(parsed.containsKey("nil") && parsed.get("nil") == null, "explicit null");
        check(warnings.isEmpty(), "valid parser input: " + warnings);
        equal(false, YamlMini.read("\uFEFFmodEnabled: false\r\n", "BOM", warnings::add).get("modEnabled"), "BOM key");
        equal(YamlMini.read("a:\n  b: 1\n", "LF", warnings::add),
                YamlMini.read("a:\r\n  b: 1\r\n", "CRLF", warnings::add), "CRLF");

        for (String construct : List.of("|", ">-", "&anchor", "*anchor", "[1,2]", "{x: y}", "!tag")) {
            warnings.clear();
            Map<String, Object> actual = YamlMini.read("rooms:\n  docs: " + construct
                    + "\n    doors:\n      doorMargin: 16\n  prefabs:\n    chance: 0.1\nregen:\n  scheduler: false",
                    "unsupported", warnings::add);
            check(!map(actual, "rooms").containsKey("doors"), "unsupported subtree must not escape: " + construct);
            check(!map(actual, "rooms").containsKey("docs"), "unsupported node omitted: " + construct);
            check(map(actual, "rooms").containsKey("prefabs"), "sibling recovery: " + construct);
            equal(false, map(actual, "regen").get("scheduler"), "root recovery");
            check(!warnings.isEmpty(), "unsupported diagnostic");
        }
        warnings.clear();
        Map<String, Object> scalar = YamlMini.read("regen:\n  scheduler: false\n    scheduler: true\n      nested: yes\n  reset: false",
                "scalar", warnings::add);
        equal(false, map(scalar, "regen").get("scheduler"), "scalar children cannot overwrite parent");
        equal(false, map(scalar, "regen").get("reset"), "recover after scalar children");
        check(!warnings.isEmpty(), "scalar-child diagnostic");
        for (String bad : List.of("   doorMargin: 16\n     deeper: 1", "      doorMargin: 16", "\tdoorMargin: 16\n    scheduler: true")) {
            Map<String, Object> invalid = YamlMini.read("rooms:\n  doors:\n    extraEdgeP: 0.4\n" + bad
                    + "\nregen:\n  scheduler: false", "indent", warnings::add);
            check(!map(map(invalid, "rooms"), "doors").containsKey("doorMargin"), "invalid indentation omitted");
            equal(false, map(invalid, "regen").get("scheduler"), "indent recovery");
        }
        Map<String, Object> list = YamlMini.read("rooms:\n  - docs:\n    doors:\n      doorMargin: 16\n  halls:\n    maxExt: 12",
                "list", warnings::add);
        check(!map(list, "rooms").containsKey("doors"), "list children isolated");
        check(map(list, "rooms").containsKey("halls"), "list sibling recovery");
        for (String malformed : List.of("\"unterminated", "\"a\"b\"", "\"bad\\q\"", "'unterminated")) {
            Map<String, Object> value = YamlMini.read("bad: " + malformed + "\n  injected: true\ngood: true",
                    "quotes", warnings::add);
            check(!value.containsKey("bad") && !value.containsKey("injected"), "bad quoted node omitted");
            equal(true, value.get("good"), "quote recovery");
        }
        equal(2L, YamlMini.read("x: 1\nx: 2", "duplicate", warnings::add).get("x"), "last valid duplicate");
        equal(1L, YamlMini.read("x: 1\nx: [2]\n  x: 3", "duplicate", warnings::add).get("x"), "invalid duplicate preserves valid value");
        check(!YamlMini.read("\"modEnabled\": false", "key", warnings::add).containsKey("modEnabled"), "quoted key unsupported");
        // Fixed-seed malformed-input smoke test: arbitrary text must not crash the stack/quote scanner.
        Random random = new Random(0x59414d4cL);
        String alphabet = " ab:#-'\"\\\t\r\n[]{}&*!012";
        for (int test = 0; test < 500; test++) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 150; i++) text.append(alphabet.charAt(random.nextInt(alphabet.length())));
            YamlMini.read(text.toString(), "fuzz", ignored -> { });
        }
        check(true, "500 malformed-input smoke cases");
        Map<String, Object> sectionAfterScalar = YamlMini.read("rooms:\n  doors: false\n    doorMargin: 16\n  halls:\n    maxExt: 6",
                "scalar-section", warnings::add);
        equal(false, map(sectionAfterScalar, "rooms").get("doors"), "scalar section preserved");
        equal(6L, map(map(sectionAfterScalar, "rooms"), "halls").get("maxExt"), "sibling after scalar section");
        check(!YamlMini.read("  rooms:\n    doors:\n      doorMargin: 16\ngood: true", "root-indent", warnings::add)
                .containsKey("rooms"), "root must start at column zero");
        check(warnings.stream().anyMatch(w -> w.contains("scalar-section: line 3")), "diagnostic contains origin and line");
    }

    private static void numbers() {
        for (Object valid : List.of(2, 2L, 2.0, 2.0f, new BigDecimal("2.000"), new BigInteger("2"))) {
            equal(2, BackroomsConfig.intRange(Map.of("n", valid), "n", 7, 0, 15, "number"), "exact integral type");
        }
        for (Object invalid : List.of(2.9, -0.1, 4294967298L, -4294967294L,
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e100,
                new BigDecimal("2.00000000000000000001"), new BigInteger("999999999999999999999"), "2", true)) {
            equal(7, BackroomsConfig.intRange(Map.of("n", invalid), "n", 7, 0, 15, "number"), "invalid int: " + invalid);
        }
        for (String invalid : List.of("2.9", "4294967298", "-4294967294", "1e100", "2.00000000000000000001",
                "2147483647.0000000001", "1e309", "9223372036854775808")) {
            equal(7, BackroomsConfig.intRange(yaml("n: " + invalid), "n", 7, 0, 15, "number"), "YAML exact int: " + invalid);
        }
        for (String endpoint : List.of("2147483647", "-2147483648")) {
            equal(Integer.valueOf(endpoint), BackroomsConfig.liftOrNull(yaml("lift: " + endpoint), "lift", "test", "p"), "signed endpoint");
        }
        for (String invalid : List.of("1.9", "4294967297", "-4294967295", "1e100", "0.0000000000000000000001")) {
            Map<String, Object> values = yaml("height: " + invalid + "\ndepth: " + invalid + "\nlift: " + invalid);
            equal(null, BackroomsConfig.heightOrNull(values, "height", "test", "p"), "invalid height");
            equal(null, BackroomsConfig.depthOrNull(values, "depth", "test", "p"), "invalid depth");
            equal(null, BackroomsConfig.liftOrNull(values, "lift", "test", "p"), "invalid lift");
        }
        equal(0, BackroomsConfig.depthOrNull(yaml("depth: 0"), "depth", "test", "p"), "explicit depth zero");
        equal(null, BackroomsConfig.heightOrNull(yaml("height: 0"), "height", "test", "p"), "height zero invalid");
        equal(null, BackroomsConfig.depthOrNull(yaml("depth: -1"), "depth", "test", "p"), "negative depth invalid");
        equal(0.25, BackroomsConfig.prob(Map.of("p", Double.NaN), "p", 0.25, "prob"), "NaN fallback");
        equal(0.25, BackroomsConfig.prob(Map.of("p", Double.POSITIVE_INFINITY), "p", 0.25, "prob"), "infinity fallback");
        equal(1.0, BackroomsConfig.prob(yaml("p: 1"), "p", 0.25, "prob"), "prob upper endpoint");
        equal(0.0, BackroomsConfig.prob(yaml("p: 0"), "p", 0.25, "prob"), "prob lower endpoint");
    }

    private static void bounds() {
        LevelConfig defaults = LevelConfig.defaults();
        for (int value : new int[]{0, 1, 2, 15}) {
            LevelConfig config = level("rooms:\n  doors:\n    doorMargin: " + value);
            equal(value, config.doorMargin, "valid doorMargin");
            check(32 - 2 * config.doorMargin > 0, "positive RNG bound");
        }
        for (String value : List.of("-1", "16", "2147483647", "4294967298", "2.9")) {
            equal(defaults.doorMargin, level("rooms:\n  doors:\n    doorMargin: " + value).doorMargin, "invalid doorMargin");
        }
        int[] maxima = {LevelConfig.MAX_COVER_RADIUS, LevelConfig.MAX_SNAP_REACH,
                LevelConfig.MAX_RESET_MARGIN, LevelConfig.MAX_REGEN_RADIUS_CHUNKS};
        String[] prefix = {"rooms:\n  prefabs:\n    coverRadius: ", "rooms:\n  halls:\n    snapReach: ",
                "regen:\n  resetMargin: ", "regen:\n  radiusChunks: "};
        for (int i = 0; i < maxima.length; i++) {
            equal(maxima[i], radii(level(prefix[i] + maxima[i]))[i], "radius upper endpoint");
            for (String invalid : List.of("-1", String.valueOf(maxima[i] + 1), "1000", "134217728", "1e100")) {
                equal(radii(defaults)[i], radii(level(prefix[i] + invalid))[i], "radius rejected: " + prefix[i] + invalid);
            }
        }
        LevelConfig zero = level("rooms:\n  halls:\n    snapReach: 0\nregen:\n  resetMargin: 0");
        equal(0, zero.snapReach, "zero snapReach");
        equal(0, zero.regenResetMargin, "zero resetMargin");
        equal(defaults.prefabCoverRadius, level(prefix[0] + "0").prefabCoverRadius, "cover min");
        equal(defaults.regenRadiusChunks, level(prefix[3] + "0").regenRadiusChunks, "regen radius min");
        equal(2, level("regen:\n  sightLevels: 3").regenSightLevels, "preserve sight-level clamp");
    }

    private static int[] radii(LevelConfig c) {
        return new int[]{c.prefabCoverRadius, c.snapReach, c.regenResetMargin, c.regenRadiusChunks};
    }

    private static void inheritance() {
        Map<String, Object> base = yaml("p:\n  enabled: true\n  rarity: f_common\n  height: 20\n  depth: 10\n  lift: -1");
        StructureEntry own = PrefabManifest.fromRoots(yaml("p:\n  depth: 0\n  lift: 0"), base, "child", false).get("p");
        equal(0, own.depth, "reset inherited depth");
        equal(0, own.lift, "reset inherited lift");
        equal(20, own.height, "inherit height");
        check(own.enabled && own.rarity == PrefabRarity.F_COMMON, "inherit enabled/rarity");
        equal(10, PrefabManifest.fromRoots(Map.of(), base, "child", false).get("p").depth, "missing entry inherits");
        equal(10, PrefabManifest.fromRoots(yaml("p:\n  depth: null"), base, "child", false).get("p").depth, "null inherits");
        equal(10, PrefabManifest.fromRoots(yaml("p:\n  depth: -1"), base, "child", false).get("p").depth, "invalid inherits");
        StructureEntry noBase = PrefabManifest.fromRoots(yaml("p:\n  inherit: false\n  depth: 0"), base, "child", false).get("p");
        check(!noBase.enabled && noBase.rarity == PrefabRarity.F_ZERO && noBase.depth == 0, "inherit false");
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            equal(PrefabRarity.F_SPECIAL, PrefabRarity.parseOrNull("F_SPECIAL", "locale", "p"), "locale-neutral rarity");
            equal(PrefabRarity.F_EPIC, PrefabRarity.parseOrNull("F_EPIC", "locale", "p"), "locale-neutral epic");
            equal(PrefabRarity.F_ZERO, PrefabRarity.parseOrNull("f0", "locale", "p"), "legacy alias");
        } finally {
            Locale.setDefault(original);
        }
    }

    private static void defaults(Path project) throws Exception {
        Path root = project.resolve("src/main/resources/backrooms_config_defaults");
        Map<String, String> expected = Map.of(
                "main.yml", "131359dbed54566a1543c370bfd06d98e8a42f6515cbc70bf13a46e108f6bdda",
                "levels/level0/level0.yml", "be0570d9c6eefc7f524009aa27026f7433142488360df53f9b08e798844ac7e3",
                "mobs.yml", "d5fde138cac909501cc7133b1862611848a6dbece632e4cec4fb7062852a613a",
                "levels/level0/mobs.yml", "2c785b90e1b2cbbbd54091954c582d7651f9de29ebb67cdb0362df7fd48852f3",
                "levels/level0_icyrooms/level0_icyrooms.yml", "9c9f51d5c75d1835b8c45c427e1183432a403a30233df97f81e5b21e6c846d86",
                "levels/level0/structures.yml", "99a2a270012c6fbee3493a57c8609db7ecb90081bb77a3beb2344181c41a7c45");
        List<String> warnings = new ArrayList<>();
        try (var paths = Files.walk(root)) {
            List<Path> files = paths.filter(Files::isRegularFile).toList();
            equal(8, files.size(), "bundled file count");
            for (Path path : files) {
                String text = Files.readString(path);
                YamlMini.read(text, path.toString(), warnings::add);
                String payload = text.lines().map(line -> line.split("#", 2)[0].stripTrailing())
                        .filter(line -> !line.isBlank()).reduce("", (a, b) -> a + b + "\n");
                String relative = root.relativize(path).toString().replace('\\', '/');
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(payload.getBytes(StandardCharsets.UTF_8)));
                equal(expected.getOrDefault(relative, "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
                        hash, "unchanged non-comment defaults: " + relative);
            }
        }
        check(warnings.isEmpty(), "bundled parser warnings: " + warnings);
        Map<String, Object> raw = yaml(Files.readString(root.resolve("levels/level0/structures.yml")));
        PrefabManifest manifest = PrefabManifest.fromRoots(raw, Map.of(), "level0", true);
        equal(64, manifest.entries().size(), "bundled manifest size");
        check(manifest.entries().values().stream().allMatch(e -> e.enabled), "enabled set unchanged");
        int[] pools = {0, 0, 15, 16, 16, 17};
        for (PrefabRarity rarity : PrefabRarity.values()) {
            equal(pools[rarity.ordinal()], manifest.enabledWithRarity(rarity).size(), "pool " + rarity);
        }
        equal(-1, manifest.get("carpet_bridges").lift, "bundled lift unchanged");
        double sum = 0;
        Map<String, Object> weights = map(yaml(Files.readString(root.resolve("main.yml"))), "prefabRarities");
        for (PrefabRarity rarity : PrefabRarity.values()) sum += ((Number) weights.get(rarity.yamlName())).doubleValue();
        check(Math.abs(sum - 1) < 1e-12, "rarity weight sum");
        // Freeze Java legacy defaults independently of the per-level YAML contract.
        String expectedJava = """
                extraEdgeP=0.35 secondDoorP=0.15 secondDoorTreeP=0.1 doorMargin=2 doorMinGap=5 hallMinLen=5 farInset=false
                prefabNewChance=true prefabChance=0.08 prefabClearFirst=true prefabAirPlace=true prefabFootprintAnchor=true prefabTallShaft=true prefabDeepShaft=true prefabMaxFootprint=96 prefabCoverRadius=3
                hallMaxExt=12 hallClipP=0.45 snapReach=6 partitionsEnabled=true partSkipP=0.05 partPairP=0.7 partLowP=0.3 partDecorP=0.5 neckLowP=0.7 neckDecorP=0.75 partPassW=3
                columnsEnabled=true colTriggerP=0.6 colCrossMin=12 colNextRowP=0.4 colSameFootP=0.9 colStopP=0.15 colJitterP=0.15 colDecorP=0.5
                lampSplit=true lampSteadyP=0.7 lampGridJitter=true lampPerLampRolls=true lampCeilingP=0.02 lampTrapP=0.005 lampSpaceModes=true lampDebugHighP=false lampPinkCarpet=false
                regenResetMargin=2 regenPlayerNear=48 regenReset=true regenResync=true regenSkipSame=true regenSplitMass=true regenDirtyResync=true regenScheduler=true regenLoadBump=false regenIntervalTicks=200 regenMaxRoomsPerCycle=3 regenRadiusChunks=8 regenLambda=2.0833333333333335E-4 regenSightCorners=true regenSightLevels=2
                seclusionEnabled=false seclusionIntervalTicks=20 seclusionSoundHalo=16
                """;
        LevelConfig legacy = LevelConfig.defaults();
        LevelConfig empty = LevelConfig.fromMap(Map.of(), "empty");
        equal(expectedJava.trim().split("\\s+").length, LevelConfig.class.getFields().length, "all Java defaults covered");
        for (String field : expectedJava.trim().split("\\s+")) {
            String[] parts = field.split("=", 2);
            Field reflected = LevelConfig.class.getField(parts[0]);
            equal(parts[1], reflected.get(legacy).toString(), "legacy default " + parts[0]);
            equal(reflected.get(legacy), reflected.get(empty), "empty config fallback " + parts[0]);
        }
        int before = events().size();
        LevelConfig level0 = LevelConfig.fromMap(yaml(Files.readString(root.resolve("levels/level0/level0.yml"))), "level0");
        LevelConfig icy = LevelConfig.fromMap(yaml(Files.readString(root.resolve("levels/level0_icyrooms/level0_icyrooms.yml"))), "icy");
        equal(before, events().size(), "bundled schemas need no validation fallback");
        Map<String, Object> level0Overrides = Map.of(
                "partSkipP", 0.03, "partPairP", 0.75, "partLowP", 0.25, "neckLowP", 0.30,
                "neckDecorP", 0.6, "colDecorP", 0.4, "regenPlayerNear", 8, "regenRadiusChunks", 3,
                "regenLambda", 0.0002083333, "seclusionEnabled", true);
        for (Field field : LevelConfig.class.getFields()) {
            equal(level0Overrides.getOrDefault(field.getName(), field.get(legacy)), field.get(level0),
                    "bundled level0 effective value " + field.getName());
            equal(field.getName().equals("regenLambda") ? 0.0002083333 : field.get(legacy), field.get(icy),
                    "bundled icy effective value " + field.getName());
        }
    }

    private static void bindings() throws InterruptedException {
        LevelConfig outer = level("seclusion:\n  enabled: true");
        PrefabManifest manifest = PrefabManifest.fromRoots(yaml("p:\n  enabled: true\n  rarity: f_common"), Map.of(), "p", true);
        BackroomsConfig.bind(outer);
        BackroomsConfig.bindManifest(manifest);
        try {
            BackroomsConfig.bind(LevelConfig.defaults());
            BackroomsConfig.bindManifest(PrefabManifest.empty());
            try {
                throw new IllegalStateException("test finally");
            } catch (IllegalStateException expected) {
                check(true, "exception path");
            } finally {
                BackroomsConfig.unbind();
            }
            check(BackroomsConfig.current() == outer && BackroomsConfig.currentManifest() == manifest, "nested bind restoration");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread thread = new Thread(() -> {
                try {
                    if (BackroomsConfig.current() == outer || BackroomsConfig.currentManifest() == manifest)
                        throw new AssertionError("ThreadLocal leaked");
                } catch (Throwable e) {
                    failure.set(e);
                }
            });
            thread.start();
            thread.join();
            equal(null, failure.get(), "thread isolation");
        } finally {
            BackroomsConfig.unbind();
        }
    }

    private static void loading(Path scratch) throws Exception {
        Path io = Files.createTempDirectory(scratch, "io-");
        Map<String, Object> fallback = Map.of("fallback", true);
        Path empty = Files.createFile(io.resolve("empty.yml"));
        check(BackroomsConfig.loadYaml(empty, "empty", () -> { throw new AssertionError("valid empty file"); }).isEmpty(),
                "empty success is not I/O failure");
        equal(fallback, BackroomsConfig.loadYaml(io.resolve("missing.yml"), "missing", () -> fallback), "missing I/O fallback");
        equal(fallback, BackroomsConfig.loadYaml(io, "directory", () -> fallback), "directory I/O fallback");
        Path malformed = io.resolve("malformed.yml");
        Files.writeString(malformed, "not YAML\n  injected: true\n", StandardCharsets.UTF_8);
        equal(fallback, BackroomsConfig.loadYaml(malformed, "malformed", () -> fallback), "wholly malformed fallback");
        Files.writeString(malformed, "not YAML\nvalid: true\n", StandardCharsets.UTF_8);
        equal(Map.of("valid", true), BackroomsConfig.loadYaml(malformed, "partial", () -> fallback), "valid siblings not discarded");
        Files.writeString(malformed, "# deliberately empty\n", StandardCharsets.UTF_8);
        check(BackroomsConfig.loadYaml(malformed, "comment-only", () -> fallback).isEmpty(), "comment-only is valid empty");
        check(PrefabManifest.fromRoots(BackroomsConfig.loadYaml(empty, "empty", () -> fallback), Map.of(), "level0", true)
                .entries().isEmpty(), "valid empty base manifest stays empty");
        equal(64, BackroomsConfig.manifestForStyle("backrooms:level0").entries().size(), "pre-init known manifest");
        check(BackroomsConfig.manifestForAlias("unknown").entries().isEmpty(), "unknown manifest remains empty");
        check(BackroomsConfig.manifestForAlias(null).entries().isEmpty(), "null manifest remains empty");
        int debugOff = events().size();
        BackroomsConfig.debug("must not log={}", 123);
        equal(debugOff, events().size(), "debug disabled by default");

        Class<?> paths = Class.forName("net.minecraftforge.fml.loading.FMLPaths");
        Path blocked = Files.createDirectory(io.resolve("blocked"));
        Files.createFile(blocked.resolve("backrooms"));
        paths.getField("directory").set(null, blocked);
        BackroomsConfig.init();
        Field inited = BackroomsConfig.class.getDeclaredField("inited");
        inited.setAccessible(true);
        equal(false, inited.get(null), "failed init remains retryable");
        equal(64, BackroomsConfig.manifestForStyle("backrooms:level0").entries().size(), "failed init base fallback");
        equal(64, BackroomsConfig.manifestForStyle("backrooms:icy_rooms").entries().size(), "failed init child fallback");

        Path success = Files.createDirectory(io.resolve("success"));
        Path base = Files.createDirectories(success.resolve("backrooms/levels/level0"));
        Files.createDirectory(base.resolve("structures.yml")); // deterministic read failure, not permissions-dependent
        Path mobs = base.resolve("mobs.yml");
        String oldMobs = "# Keep existing level settings\notherMob:\n  enabled: false\n";
        Files.writeString(mobs, oldMobs, StandardCharsets.UTF_8);
        Path child = Files.createDirectories(success.resolve("backrooms/levels/level0_icyrooms"));
        Files.writeString(child.resolve("structures.yml"), "pillar_room:\n  enabled: false\n", StandardCharsets.UTF_8);
        Path main = success.resolve("backrooms/main.yml");
        Files.writeString(main, "modEnabled: false\ndebugLogging: true\n", StandardCharsets.UTF_8);
        paths.getField("directory").set(null, success);
        events().clear();
        BackroomsConfig.init();
        equal(true, inited.get(null), "init retry succeeded");
        check(!BackroomsConfig.isModEnabled(), "existing main.yml preserved");
        equal("modEnabled: false\ndebugLogging: true\n", Files.readString(main), "copyMissing preserves content");
        Map<String, Object> localMobs = BackroomsConfig.loadMobSettings("levels/level0/mobs.yml");
        check(!localMobs.containsKey("yellowSlime"), "absent section remains absent for global fallback");
        equal(false, map(localMobs, "otherMob").get("enabled"), "unrelated mob settings survive");
        equal(oldMobs, Files.readString(mobs), "reading did not rewrite mobs.yml");
        Map<String, Object> slimeDefaults = map(BackroomsConfig.bundledMobSettings(), "yellowSlime");
        check(!map(slimeDefaults, "loot").isEmpty(), "bundled global slime loot exists");
        equal(false, slimeDefaults.get("disable-global"), "global toggle defaults off");
        check(!slimeDefaults.containsKey("spawnChance"), "only Level 0 has a spawn chance");
        Files.delete(child.resolve("mobs.yml"));
        check(BackroomsConfig.loadMobSettings("levels/level0_icyrooms/mobs.yml").isEmpty(), "missing mob file");
        Files.writeString(mobs, oldMobs + "yellowSlime:\n  loot:\n", StandardCharsets.UTF_8);
        Map<String, Object> ownMobs = BackroomsConfig.loadMobSettings("levels/level0/mobs.yml");
        check(map(map(ownMobs, "yellowSlime"), "loot").isEmpty(), "empty loot disables the fallback");
        equal(false, map(ownMobs, "otherMob").get("enabled"), "unrelated mob settings survive");
        equal(64, BackroomsConfig.manifestForStyle("backrooms:level0").entries().size(), "unreadable base uses bundled manifest");
        PrefabManifest inherited = BackroomsConfig.manifestForStyle("backrooms:icy_rooms");
        equal(64, inherited.entries().size(), "child inherits fallback base");
        check(!inherited.get("pillar_room").enabled && inherited.get("cross_room").enabled, "own overrides survive fallback base");
        check(events().stream().anyMatch(e -> e.contains("config loaded: modEnabled=false levels=")), "SLF4J placeholders preserved");
        check(events().stream().noneMatch(e -> e.contains("%s")), "no printf placeholders");
        for (String alias : List.of("level0", "level0_icyrooms")) {
            check(Files.isRegularFile(success.resolve("backrooms/levels/" + alias + "/" + alias + ".yml")), "missing level file copied");
        }
        Files.writeString(main, "modEnabled: true\n", StandardCharsets.UTF_8);
        BackroomsConfig.init();
        check(!BackroomsConfig.isModEnabled(), "successful init is one-shot, not reload");
        int before = events().size();
        BackroomsConfig.debug("value={}", 123);
        equal(before + 1, events().size(), "debug enabled");
        equal("[backrooms] config: value=123", events().get(events().size() - 1), "debug formats argument");
    }

    private static void emptyManifestInit(Path scratch) throws Exception {
        // Re-create startup in the adapter-only JVM; never point at the user's config directory.
        Field inited = BackroomsConfig.class.getDeclaredField("inited");
        inited.setAccessible(true);
        inited.setBoolean(null, false);
        Path root = Files.createTempDirectory(scratch, "empty-manifest-");
        Path base = Files.createDirectories(root.resolve("backrooms/levels/level0"));
        Files.writeString(base.resolve("structures.yml"), "# intentionally no base prefabs\n", StandardCharsets.UTF_8);
        Path child = Files.createDirectories(root.resolve("backrooms/levels/level0_icyrooms"));
        Files.createDirectory(child.resolve("structures.yml")); // unreadable child must inherit the empty base
        Class.forName("net.minecraftforge.fml.loading.FMLPaths").getField("directory").set(null, root);
        BackroomsConfig.init();
        check(BackroomsConfig.manifestForStyle("backrooms:level0").entries().isEmpty(), "init honours intentionally empty base");
        check(BackroomsConfig.manifestForStyle("backrooms:icy_rooms").entries().isEmpty(), "failed child inherits actual empty base");
        int before = events().size();
        BackroomsConfig.debug("disabled after next startup={}", 1);
        equal(before, events().size(), "next startup restores debugLogging=false");

        inited.setBoolean(null, false);
        Path malformedRoot = Files.createTempDirectory(scratch, "malformed-manifest-");
        Path malformedBase = Files.createDirectories(malformedRoot.resolve("backrooms/levels/level0"));
        Files.writeString(malformedBase.resolve("structures.yml"), "this is not YAML\n", StandardCharsets.UTF_8);
        Class.forName("net.minecraftforge.fml.loading.FMLPaths").getField("directory").set(null, malformedRoot);
        BackroomsConfig.init();
        equal(64, BackroomsConfig.manifestForStyle("backrooms:level0").entries().size(), "init malformed base uses bundled fallback");
        equal(64, BackroomsConfig.manifestForStyle("backrooms:icy_rooms").entries().size(), "init child inherits malformed-base fallback");
    }

    @SuppressWarnings("unchecked")
    private static List<String> events() throws ReflectiveOperationException {
        return (List<String>) Class.forName("org.slf4j.Logger").getField("EVENTS").get(null);
    }

    private static LevelConfig level(String text) {
        return LevelConfig.fromMap(yaml(text), "test");
    }

    private static Map<String, Object> yaml(String text) {
        return YamlMini.read(text, "test");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> parent, String key) {
        Object value = parent.get(key);
        if (!(value instanceof Map)) throw new AssertionError("Not a map: " + key + " in " + parent);
        return (Map<String, Object>) value;
    }

    private static void equal(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + ": expected=" + expected + ", actual=" + actual);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}

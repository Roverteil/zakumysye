package com.example.backrooms.config;

import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.gen.LevelStyles;
import com.example.backrooms.world.gen.PrefabRooms;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Mod configuration (config/backrooms/*.yml), parsed by the dependency-free YamlMini.
 * Missing files are copied from /backrooms_config_defaults/ with comments intact.
 * Existing files are never overwritten. Changes require a game restart.
 * Invalid values warn and fall back per field; read failures fall back for the whole file.
 *
 * File layout:
 * config/backrooms/main.yml, mobs.yml,
 * config/backrooms/levels/&lt;alias&gt;/&lt;alias&gt;.yml, mobs.yml, structures.yml
 * (alias = /backrooms teleport alias: level0 or level0_icyrooms).
 */
public class BackroomsConfig {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String DIR = "backrooms";
    private static final String DEFAULTS_ROOT = "/backrooms_config_defaults/";
    /** Sublevels inherit structures.yml from the base level. */
    private static final String BASE_ALIAS = "level0";

    private static boolean modEnabled = true;
    private static boolean debugLogging = false;
    private static final Map<String, LevelConfig> LEVELS = new HashMap<>();
    private static final LevelConfig DEFAULTS = LevelConfig.defaults();
    // Bind the config and manifest as a pair; nested unbinds pop only their own pair.
    private static final ThreadLocal<java.util.ArrayDeque<LevelConfig>> CURRENT =
            ThreadLocal.withInitial(java.util.ArrayDeque::new);
    /** Rarity weights come from main.yml; each alias has its own manifest. */
    private static final Map<PrefabRarity, Double> RARITY_WEIGHTS = new EnumMap<>(PrefabRarity.class);
    private static final Map<String, PrefabManifest> MANIFESTS = new HashMap<>();
    private static final ThreadLocal<java.util.ArrayDeque<PrefabManifest>> MANIFEST_CURRENT =
            ThreadLocal.withInitial(java.util.ArrayDeque::new);
    private static final Map<String, Object> DEFAULT_STRUCTURES = defaultStructures();
    /** Bundled level0/structures.yml for unbound callers and I/O fallback. */
    private static final PrefabManifest DEFAULT_MANIFEST =
            PrefabManifest.fromRoots(DEFAULT_STRUCTURES, Map.of(), BASE_ALIAS, true);
    private static boolean styleWarned = false;
    private static boolean inited = false;

    private BackroomsConfig() {
    }

    /** Call from the mod constructor to ensure this runs before world generation. */
    public static synchronized void init() {
        if (inited) {
            return;
        }
        Path root = FMLPaths.CONFIGDIR.get().resolve(DIR);
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            LOG.warn("[backrooms] config dir {} not created, defaults in memory: {}", root, e.toString());
            for (String alias : ModDimensions.ALIASES.keySet()) {
                LEVELS.put(alias, DEFAULTS);
                MANIFESTS.put(alias, fallbackManifest(alias));
            }
            // Leave initialization incomplete so it can be retried after the directory issue is fixed.
            return;
        }
        copyMissing(root, "main.yml");
        copyMissing(root, "mobs.yml");
        Map<String, Object> main = loadYaml(root.resolve("main.yml"), "main");
        modEnabled = bool(main, "modEnabled", true, "main");
        debugLogging = bool(main, "debugLogging", false, "main");
        parseRarityWeights(main);
        Map<String, Map<String, Object>> structRaw = new HashMap<>();
        for (String alias : ModDimensions.ALIASES.keySet()) {
            copyMissing(root, "levels/" + alias + "/" + alias + ".yml");
            copyMissing(root, "levels/" + alias + "/mobs.yml");
            copyMissing(root, "levels/" + alias + "/structures.yml");
            Map<String, Object> level = loadYaml(root.resolve("levels/" + alias + "/" + alias + ".yml"), alias);
            LEVELS.put(alias, LevelConfig.fromMap(level, alias));
            structRaw.put(alias, loadYaml(root.resolve("levels/" + alias + "/structures.yml"),
                    alias + "/structures", () -> bundledStructures(alias)));
        }
        Map<String, Object> baseStruct = structRaw.getOrDefault(BASE_ALIAS, Map.of());
        for (String alias : ModDimensions.ALIASES.keySet()) {
            MANIFESTS.put(alias, PrefabManifest.fromRoots(structRaw.getOrDefault(alias, Map.of()),
                    baseStruct, alias, BASE_ALIAS.equals(alias)));
        }
        for (Map.Entry<String, PrefabManifest> me : MANIFESTS.entrySet()) {
            for (StructureEntry se : me.getValue().entries().values()) {
                if (se.enabled && PrefabRooms.byShortId(se.id).isEmpty()) {
                    warn(me.getKey() + "/structures: unknown prefab '" + se.id
                            + "' — treated as code room until registered in PrefabRooms");
                }
            }
        }
        debug("config loaded: modEnabled={} levels={}", modEnabled, LEVELS.keySet());
        for (String alias : ModDimensions.ALIASES.keySet()) {
            PrefabManifest mf = MANIFESTS.get(alias);
            debug("structures " + alias + ": " + mf.entries().size() + " entries");
        }
        inited = true;
    }

    static Map<String, Object> loadMobSettings(String relativePath) {
        Path root = FMLPaths.CONFIGDIR.get().resolve(DIR);
        Path file = root.resolve(relativePath);
        return Files.notExists(file) ? Map.of() : loadYaml(file, relativePath);
    }

    static Map<String, Object> bundledMobSettings() {
        try {
            return readBundledYaml("mobs.yml");
        } catch (IOException e) {
            warn("bundled mobs.yml unreadable: " + e.getMessage());
            return Map.of();
        }
    }

    public static boolean isModEnabled() {
        return modEnabled;
    }

    public static boolean isDebugLogging() {
        return debugLogging;
    }

    /** Level config by dimension, for server code with a ServerLevel. */
    public static LevelConfig levelForDimension(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim) {
        return levelForStyle(ModDimensions.styleFor(dim));
    }

    /** Level config by generator style (LevelStyles.LEVEL0 or ICY_ROOMS). */
    public static LevelConfig levelForStyle(String style) {
        return LEVELS.getOrDefault(aliasForStyle(style), DEFAULTS);
    }

    /** Config folder/file alias by style; unknown styles fall back to level0 and warn once. */
    public static String aliasForStyle(String style) {
        if (LevelStyles.LEVEL0.equals(style)) {
            return "level0";
        }
        if (LevelStyles.ICY_ROOMS.equals(style)) {
            return "level0_icyrooms";
        }
        if (!styleWarned) {
            styleWarned = true;
            LOG.warn("[backrooms] unknown level style {}, level0 config fallback", style);
        }
        return "level0";
    }

    /**
     * Current config for static generator helpers.
     * carve() and debug commands bind the level config. Unbound callers (such as
     * GenVectors and replica validation) use LevelConfig.defaults(), not disk settings.
     */
    public static LevelConfig current() {
        LevelConfig bound = CURRENT.get().peekLast();
        return bound != null ? bound : DEFAULTS;
    }

    /** Bind the config, then call bindManifest and pair both with unbind in a finally block. */
    public static void bind(LevelConfig cfg) {
        if (cfg != null) {
            CURRENT.get().addLast(cfg);
        }
    }

    /** Pop the current binding pair without disturbing any outer carve binding. */
    public static void unbind() {
        CURRENT.get().pollLast();
        MANIFEST_CURRENT.get().pollLast();
    }

    /** Bind the prefab manifest alongside the config in carve() and debug commands. */
    public static void bindManifest(PrefabManifest mf) {
        if (mf != null) {
            MANIFEST_CURRENT.get().addLast(mf);
        }
    }

    /**
     * Current manifest for prefab lookup. Unbound callers use the bundled level0 manifest.
     */
    public static PrefabManifest currentManifest() {
        PrefabManifest bound = MANIFEST_CURRENT.get().peekLast();
        return bound != null ? bound : DEFAULT_MANIFEST;
    }

    private static Map<String, Object> defaultStructures() {
        try {
            return readBundledYaml("levels/" + BASE_ALIAS + "/structures.yml");
        } catch (IOException e) {
            LOG.warn("[backrooms] default structures unreadable ({}), 4-entry fallback",
                    e.toString());
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pillar_room", Map.of("enabled", true, "rarity", "f_common"));
        m.put("cross_room", Map.of("enabled", true, "rarity", "f_common"));
        m.put("hole_room", Map.of("enabled", true, "rarity", "f_uncommon"));
        m.put("tall_hall", Map.of("enabled", true, "rarity", "f_rare"));
        return m;
    }

    private static Map<String, Object> bundledStructures(String alias) {
        if (BASE_ALIAS.equals(alias)) {
            return DEFAULT_STRUCTURES;
        }
        try {
            return readBundledYaml("levels/" + alias + "/structures.yml");
        } catch (IOException e) {
            warn(alias + "/structures: bundled default unreadable — inherit level0");
            return Map.of();
        }
    }

    private static PrefabManifest fallbackManifest(String alias) {
        return BASE_ALIAS.equals(alias) ? DEFAULT_MANIFEST
                : PrefabManifest.fromRoots(bundledStructures(alias), DEFAULT_STRUCTURES, alias, false);
    }

    private static Map<String, Object> readBundledYaml(String rel) throws IOException {
        try (InputStream in = BackroomsConfig.class.getResourceAsStream(DEFAULTS_ROOT + rel)) {
            if (in == null) {
                throw new IOException("missing resource " + rel);
            }
            return YamlMini.read(new String(in.readAllBytes(), StandardCharsets.UTF_8), "default/" + rel);
        }
    }

    // --- Rarities and manifests ---

    /** Rarity weights from main.yml must sum to 1.0; invalid weights warn and fall back to defaults. */
    private static void parseRarityWeights(Map<String, Object> main) {
        Map<String, Object> section = section(main, "prefabRarities", "main");
        for (PrefabRarity r : PrefabRarity.values()) {
            RARITY_WEIGHTS.put(r, prob(section, r.yamlName(), r.defaultWeight(), "main"));
        }
        double sum = 0.0;
        for (double w : RARITY_WEIGHTS.values()) {
            sum += w;
        }
        if (Math.abs(sum - 1.0) > 1e-9) {
            warn("main: prefabRarities weights sum=" + sum + " (need 1.0) — defaults");
            for (PrefabRarity r : PrefabRarity.values()) {
                RARITY_WEIGHTS.put(r, r.defaultWeight());
            }
        }
    }

    /** Rarity roll weight; uses the enum default before initialization. */
    public static double rarityWeight(PrefabRarity rarity) {
        Double w = RARITY_WEIGHTS.get(rarity);
        return w != null ? w : rarity.defaultWeight();
    }

    /** Dimension's prefab manifest by folder alias; unknown aliases return an empty manifest. */
    public static PrefabManifest manifestForAlias(String alias) {
        PrefabManifest mf = MANIFESTS.get(alias);
        if (mf != null) {
            return mf;
        }
        return alias != null && ModDimensions.ALIASES.containsKey(alias)
                ? fallbackManifest(alias) : PrefabManifest.empty();
    }

    /** Manifest by generator style; unknown styles use the level0 manifest. */
    public static PrefabManifest manifestForStyle(String style) {
        return manifestForAlias(aliasForStyle(style));
    }

    /** Manifest by dimension, for server code with a ServerLevel. */
    public static PrefabManifest manifestForDimension(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim) {
        return manifestForStyle(ModDimensions.styleFor(dim));
    }

    // --- Validated values (warn and use the default if invalid) ---

    @SuppressWarnings("unchecked")
    static Map<String, Object> section(Map<String, Object> root, String key, String alias) {
        if (root == null) {
            return Map.of();
        }
        Object v = root.get(key);
        if (v instanceof Map) {
            return (Map<String, Object>) v;
        }
        if (v != null) {
            warn(alias + ": section '" + key + "' is not a map — defaults");
        }
        return Map.of();
    }

    static double prob(Map<String, Object> m, String key, double def, String alias) {
        return doubleRange(m, key, def, 0.0, 1.0, alias);
    }

    static int intMin(Map<String, Object> m, String key, int def, int min, String alias) {
        return intRange(m, key, def, min, Integer.MAX_VALUE, alias);
    }

    static int intRange(Map<String, Object> m, String key, int def, int min, int max, String alias) {
        Integer value = intOrNull(m, key, min, max, alias, "default " + def);
        return value != null ? value : def;
    }

    /** Require an in-range whole number before conversion; 2.0 is valid, 2.9 is not. */
    private static Integer intOrNull(Map<String, Object> m, String key, int min, int max,
                                     String context, String fallback) {
        Object v = m == null ? null : m.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof Number number) {
            try {
                int value = new BigDecimal(number.toString()).intValueExact();
                if (value >= min && value <= max) {
                    return value;
                }
            } catch (ArithmeticException | NumberFormatException ignored) {
                // Reject fractional, overflowing, or non-finite values instead of truncating or wrapping.
            }
        }
        warn(context + ": '" + key + "'=" + v + " is not an integer in [" + min + "," + max
                + "] — " + fallback);
        return null;
    }

    /** Require a finite number in [min,max]; invalid values fall back to the default. */
    static double doubleRange(Map<String, Object> m, String key, double def,
                              double min, double max, String alias) {
        Object v = m == null ? null : m.get(key);
        double d;
        if (v instanceof Number) {
            d = ((Number) v).doubleValue();
        } else {
            if (v != null) {
                warn(alias + ": '" + key + "' is not a number — default " + def);
            }
            return def;
        }
        if (!Double.isFinite(d) || d < min || d > max) {
            warn(alias + ": '" + key + "'=" + v + " out of [" + min + "," + max + "] — default " + def);
            return def;
        }
        return d;
    }

    static boolean bool(Map<String, Object> m, String key, boolean def, String alias) {
        Object v = m == null ? null : m.get(key);
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v != null) {
            warn(alias + ": '" + key + "' is not true/false — default " + def);
        }
        return def;
    }

    /**
     * Three-state boolean for inheritance: null lets the caller use the base value
     * or the default. A non-boolean value warns and returns null.
     */
    static Boolean boolOrNull(Map<String, Object> m, String key, String alias) {
        Object v = m == null ? null : m.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        warn(alias + ": '" + key + "' is not true/false — inherit/default");
        return null;
    }

    /**
     * Declared {@code height} in structures.yml, in blocks.
     * Accepts integers of at least 1. Null or missing values inherit (or use the NBT height).
     * A bare {@code height:} parses as a map, so it warns and returns null.
     */
    static Integer heightOrNull(Map<String, Object> m, String key, String alias, String prefabId) {
        return intOrNull(m, key, 1, Integer.MAX_VALUE,
                alias + ": prefab '" + prefabId + "'", "inherit/default");
    }

    /**
     * Elevator {@code depth} in structures.yml, measured down in blocks.
     * Null or missing values inherit; an explicit 0 clears the inherited depth.
     * Accepts nonnegative integers; the generator clamps to fit the geometry.
     */
    static Integer depthOrNull(Map<String, Object> m, String key, String alias, String prefabId) {
        return intOrNull(m, key, 0, Integer.MAX_VALUE,
                alias + ": prefab '" + prefabId + "'", "inherit/default");
    }

    /**
     * The {@code lift} field in structures.yml shifts NBT placement vertically in blocks.
     * Null or missing values inherit (or default to 0). Accepts any int:
     * 0 leaves placement unchanged, negative lowers it, and positive raises it.
     * Invalid values warn and return null for inheritance or fallback. Parsing is exact;
     * the generator clamps to world bounds (see liftPartsOf).
     */
    static Integer liftOrNull(Map<String, Object> m, String key, String alias, String prefabId) {
        return intOrNull(m, key, Integer.MIN_VALUE, Integer.MAX_VALUE,
                alias + ": prefab '" + prefabId + "'", "inherit/default");
    }

    static void warn(String msg) {
        LOG.warn("[backrooms] config: {}", msg);
    }

    static void debug(String format, Object... args) {
        if (debugLogging) {
            LOG.info("[backrooms] config: " + format, args);
        }
    }

    private static void copyMissing(Path root, String rel) {
        Path target = root.resolve(rel);
        if (Files.exists(target)) {
            return;
        }
        try {
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            try (InputStream in = BackroomsConfig.class.getResourceAsStream(DEFAULTS_ROOT + rel)) {
                if (in == null) {
                    LOG.warn("[backrooms] config: no default for {}, skipped", rel);
                    return;
                }
                Files.copy(in, target);
            }
            LOG.info("[backrooms] config: default written {}", target);
        } catch (FileAlreadyExistsException e) {
            // Another process created the file after the existence check; leave it intact.
        } catch (IOException e) {
            LOG.warn("[backrooms] config: cannot write default {}: {}", target, e.toString());
        }
    }

    private static Map<String, Object> loadYaml(Path file, String alias) {
        return loadYaml(file, alias, Map::of);
    }

    /** Empty and comment-only files are valid; wholly malformed input or I/O errors use the fallback. */
    static Map<String, Object> loadYaml(Path file, String alias, Supplier<Map<String, Object>> fallback) {
        try (InputStream in = Files.newInputStream(file)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            boolean[] malformed = {false};
            Map<String, Object> parsed = YamlMini.read(text, alias, message -> {
                malformed[0] = true;
                warn(message);
            });
            if (parsed.isEmpty() && malformed[0]) {
                warn(alias + ": no valid YAML entries — defaults");
                return fallback.get();
            }
            return parsed;
        } catch (IOException e) {
            warn(alias + ": " + file.getFileName() + " unreadable (" + e.getMessage() + ") — defaults");
            return fallback.get();
        }
    }
}

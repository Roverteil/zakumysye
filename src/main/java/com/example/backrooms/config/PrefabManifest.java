package com.example.backrooms.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Prefab manifest for one dimension: all {@code structures.yml} entries after
 * merging inherited entries from level0.
 * Immutable after loading; the generator selects entries from rarity pools.
 */
public class PrefabManifest {
    private final Map<String, StructureEntry> entries;
    /** Enabled prefabs grouped by rarity and sorted by ID. */
    private final Map<PrefabRarity, List<StructureEntry>> byRarity;

    private PrefabManifest(Map<String, StructureEntry> entries) {
        this.entries = Collections.unmodifiableMap(entries);
        Map<PrefabRarity, List<StructureEntry>> m = new EnumMap<>(PrefabRarity.class);
        for (PrefabRarity r : PrefabRarity.values()) {
            m.put(r, new ArrayList<>());
        }
        for (StructureEntry e : entries.values()) {
            if (e.enabled && e.rarity != PrefabRarity.F_ZERO) {
                m.get(e.rarity).add(e);
            }
        }
        for (List<StructureEntry> l : m.values()) {
            l.sort((a, b) -> a.id.compareTo(b.id));
            ((ArrayList<StructureEntry>) l).trimToSize();
        }
        Map<PrefabRarity, List<StructureEntry>> ro = new EnumMap<>(PrefabRarity.class);
        for (Map.Entry<PrefabRarity, List<StructureEntry>> e : m.entrySet()) {
            ro.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
        }
        this.byRarity = Collections.unmodifiableMap(ro);
    }

    public static PrefabManifest empty() {
        return new PrefabManifest(new LinkedHashMap<>());
    }

    /**
     * Build the manifest for a dimension alias.
     *
     * @param ownRoot     root of this dimension's structures.yml, mapping each ID to its fields
     * @param baseRoot    root of level0's structures.yml for inheritance
     * @param alias       dimension alias for warnings
     * @param isBaseAlias true for level0, which never inherits and ignores {@code inherit}
     */
    public static PrefabManifest fromRoots(Map<String, Object> ownRoot, Map<String, Object> baseRoot,
                                           String alias, boolean isBaseAlias) {
        if (ownRoot == null) {
            ownRoot = Map.of();
        }
        if (baseRoot == null) {
            baseRoot = Map.of();
        }
        // The base level never inherits.
        Map<String, StructureEntry> base = new LinkedHashMap<>();
        if (!isBaseAlias) {
            for (Map.Entry<String, Object> e : baseRoot.entrySet()) {
                StructureEntry be = StructureEntry.fromEntry(e.getKey(), e.getValue(), "level0", null, false);
                if (be != null) {
                    base.put(e.getKey(), be);
                }
            }
        }
        Map<String, StructureEntry> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ownRoot.entrySet()) {
            StructureEntry se = isBaseAlias
                    ? StructureEntry.fromEntry(e.getKey(), e.getValue(), alias, null, false)
                    : StructureEntry.fromEntry(e.getKey(), e.getValue(), alias, base.get(e.getKey()), true);
            if (se != null) {
                out.put(e.getKey(), se);
            }
        }
        if (!isBaseAlias) {
            // Inherit entire entries missing from this dimension's file.
            for (Map.Entry<String, StructureEntry> e : base.entrySet()) {
                out.putIfAbsent(e.getKey(), e.getValue());
            }
        }
        return new PrefabManifest(out);
    }

    /** All entries, including disabled entries and f_zero. */
    public Map<String, StructureEntry> entries() {
        return entries;
    }

    public StructureEntry get(String id) {
        return entries.get(id);
    }

    /** Enabled prefabs for a rarity, in deterministic order; an empty pool yields a code-generated room. */
    public List<StructureEntry> enabledWithRarity(PrefabRarity rarity) {
        List<StructureEntry> l = byRarity.get(rarity);
        return l != null ? l : List.of();
    }
}

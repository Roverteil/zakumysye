package com.example.backrooms.config;

import java.util.Map;

/**
 * An immutable {@code structures.yml} entry after applying inheritance.
 * Its key is the .nbt filename without the extension.
 *
 * Without a base entry, missing fields default to {@code enabled=false},
 * {@code rarity=f_zero} (never generated), {@code height=null} (NBT height),
 * {@code depth=null} (0, no downward extension),
 * {@code lift=null} (0, no shift; negative lowers placement, positive raises it),
 * and {@code palette=true} (replace blocks to match the sublevel style).
 */
public class StructureEntry {
    public final String id;
    public final boolean enabled;
    public final PrefabRarity rarity;
    /** Declared height; null uses NBT height. The generator checks geometric bounds. */
    public final Integer height;
    /**
     * Declared elevator depth in blocks: NBT starts at {@code FLOOR_Y - D} and
     * the lower shell mirrors the upper shell. Null or 0 keeps normal placement.
     */
    public final Integer depth;
    /**
     * Vertical shift from normal NBT placement, in blocks: 0 leaves it unchanged,
     * negative lowers it, and positive raises it (null is 0). Applied after depth:
     * {@code origin = FLOOR_Y - D + lift}; both shells move with the NBT.
     */
    public final Integer lift;
    public final boolean palette;

    public StructureEntry(String id, boolean enabled, PrefabRarity rarity, Integer height, Integer depth,
                          Integer lift, boolean palette) {
        this.id = id;
        this.enabled = enabled;
        this.rarity = rarity;
        this.height = height;
        this.depth = depth;
        this.lift = lift;
        this.palette = palette;
    }

    /** Defaults: disabled, f_zero, NBT height, zero depth and shift, and palette replacement on. */
    public static StructureEntry defaults(String id) {
        return new StructureEntry(id, false, PrefabRarity.F_ZERO, null, null, null, true);
    }

    /**
     * Build an entry from its own map, falling back to the base entry.
     *
     * @param id         prefab ID (NBT filename without the extension)
     * @param raw        entry value from this dimension's structures.yml; null if missing
     * @param alias      dimension alias for warnings
     * @param base       base level (level0) entry, or null
     * @param canInherit false for the base level, which ignores {@code inherit}
     * @return the entry, or null with a warning if the supplied value is not a map
     */
    @SuppressWarnings("unchecked")
    public static StructureEntry fromEntry(String id, Object raw, String alias,
                                           StructureEntry base, boolean canInherit) {
        if (raw == null) {
            // Missing entry: inherit the whole entry or use defaults.
            if (canInherit && base != null) {
                return base;
            }
            return defaults(id);
        }
        if (!(raw instanceof Map)) {
            BackroomsConfig.warn(alias + ": prefab '" + id + "' is not a map — skipped");
            return null;
        }
        Map<String, Object> own = (Map<String, Object>) raw;
        boolean useBase = false;
        if (canInherit && base != null) {
            Boolean inherit = BackroomsConfig.boolOrNull(own, "inherit", alias);
            useBase = inherit == null || inherit;
        }
        Boolean enabled = BackroomsConfig.boolOrNull(own, "enabled", alias);
        PrefabRarity rarity = PrefabRarity.parseOrNull(own.get("rarity"), alias, id);
        Integer height = BackroomsConfig.heightOrNull(own, "height", alias, id);
        Integer depth = BackroomsConfig.depthOrNull(own, "depth", alias, id);
        Integer lift = BackroomsConfig.liftOrNull(own, "lift", alias, id);
        Boolean palette = BackroomsConfig.boolOrNull(own, "palette", alias);
        return new StructureEntry(
                id,
                enabled != null ? enabled : (useBase ? base.enabled : false),
                rarity != null ? rarity : (useBase ? base.rarity : PrefabRarity.F_ZERO),
                height != null ? height : (useBase ? base.height : null),
                depth != null ? depth : (useBase ? base.depth : null),
                lift != null ? lift : (useBase ? base.lift : null),
                palette != null ? palette : (useBase ? base.palette : true));
    }
}

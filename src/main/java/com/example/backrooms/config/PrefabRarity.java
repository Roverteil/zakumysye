package com.example.backrooms.config;

import java.util.Locale;

/**
 * Prefab rarity tiers.
 * Global {@code prefabRarities} weights in {@code main.yml} apply after the level YAML's
 * {@code chance} roll selects the prefab branch.
 * A tier with no enabled prefabs falls back to a code-generated room.
 */
public enum PrefabRarity {
    F_ZERO("f_zero", 0.0),
    F_SPECIAL("f_special", 0.05),
    F_EPIC("f_epic", 0.05),
    F_RARE("f_rare", 0.15),
    F_UNCOMMON("f_uncommon", 0.30),
    F_COMMON("f_common", 0.45);

    private final String yamlName;
    private final double defaultWeight;

    PrefabRarity(String yamlName, double defaultWeight) {
        this.yamlName = yamlName;
        this.defaultWeight = defaultWeight;
    }

    public String yamlName() {
        return yamlName;
    }

    public double defaultWeight() {
        return defaultWeight;
    }

    /**
     * Parse {@code rarity} from structures.yml.
     * Null, missing, or unknown values return null so the caller can inherit or use
     * {@link #F_ZERO}. Unknown values also warn.
     * {@code f0} is an alias for the canonical name {@code f_zero}.
     */
    public static PrefabRarity parseOrNull(Object raw, String alias, String prefabId) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String s) {
            String n = s.trim().toLowerCase(Locale.ROOT);
            for (PrefabRarity r : values()) {
                if (r.yamlName.equals(n)) {
                    return r;
                }
            }
            if (n.equals("f0")) {
                return F_ZERO;
            }
        }
        BackroomsConfig.warn(alias + ": prefab '" + prefabId
                + "' has bad rarity '" + raw + "' — inherit/default (f_zero)");
        return null;
    }
}

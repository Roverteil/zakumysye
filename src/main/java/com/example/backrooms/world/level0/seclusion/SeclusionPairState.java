package com.example.backrooms.world.level0.seclusion;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-thread state. A sweep of one dimension must never erase another dimension's baseline. */
public final class SeclusionPairState {
    private final Map<String, Map<Pair, Boolean>> dimensions = new HashMap<>();

    public record Pair(UUID first, UUID second) {
        public static Pair of(UUID a, UUID b) {
            return a.compareTo(b) < 0 ? new Pair(a, b) : new Pair(b, a);
        }
    }

    /** null means first observation, which still requires reconciliation of the client. */
    public Boolean put(String dimension, UUID a, UUID b, boolean visible) {
        return dimensions.computeIfAbsent(dimension, key -> new HashMap<>()).put(Pair.of(a, b), visible);
    }

    public void retain(String dimension, Set<Pair> alive) {
        Map<Pair, Boolean> pairs = dimensions.get(dimension);
        if (pairs == null) return;
        pairs.keySet().retainAll(alive);
        if (pairs.isEmpty()) dimensions.remove(dimension);
    }

    public void removePlayer(UUID player) {
        dimensions.values().forEach(pairs -> pairs.keySet().removeIf(
                pair -> pair.first.equals(player) || pair.second.equals(player)));
        dimensions.values().removeIf(Map::isEmpty);
    }

    public void clear() {
        dimensions.clear();
    }
}

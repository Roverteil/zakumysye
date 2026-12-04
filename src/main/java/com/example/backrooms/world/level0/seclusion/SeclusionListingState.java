package com.example.backrooms.world.level0.seclusion;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Server-thread intention baseline plus mandatory repairs reported by the actual outbound writer. */
public final class SeclusionListingState {
    private final Map<UUID, Set<UUID>> hidden = new HashMap<>();
    private final Map<UUID, Set<UUID>> dirty = new HashMap<>();

    public void rewritten(UUID observer, UUID subject) {
        dirty.computeIfAbsent(observer, key -> new HashSet<>()).add(subject);
    }

    /** A rewrite invalidates delivery assumptions even if the latest intention equals the old baseline. */
    public Map<UUID, Boolean> reconcile(UUID observer, Set<UUID> subjects, Predicate<UUID> isHidden) {
        Set<UUID> previous = hidden.getOrDefault(observer, Set.of());
        Set<UUID> repairs = dirty.remove(observer);
        Set<UUID> next = new HashSet<>();
        Map<UUID, Boolean> listings = new HashMap<>();
        for (UUID subject : subjects) {
            boolean now = isHidden.test(subject);
            if (now) next.add(subject);
            if (now != previous.contains(subject) || (repairs != null && repairs.contains(subject))) {
                listings.put(subject, !now);
            }
        }
        hidden.put(observer, Set.copyOf(next));
        return Map.copyOf(listings);
    }

    public void retain(Set<UUID> online) {
        hidden.keySet().retainAll(online);
        dirty.keySet().retainAll(online);
    }

    public void removePlayer(UUID player) {
        hidden.remove(player);
        dirty.remove(player);
        // Subject baselines are pruned by the next reconcile; all values are immutable snapshots.
    }

    public boolean isEmpty() {
        return hidden.isEmpty() && dirty.isEmpty();
    }

    public void clear() {
        hidden.clear();
        dirty.clear();
    }
}

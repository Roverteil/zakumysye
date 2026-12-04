package com.example.backrooms.world.level0.seclusion;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Published by the server thread. Contains no Minecraft objects or mutable world collections. */
public record SeclusionSnapshot(Map<UUID, PlayerView> players, Map<EntityKey, UUID> owners) {
    public static final SeclusionSnapshot EMPTY = new SeclusionSnapshot(Map.of(), Map.of());

    public SeclusionSnapshot {
        players = Map.copyOf(players);
        owners = Map.copyOf(owners);
    }

    public record EntityKey(String dimension, int id) { }

    public record Anchor(String dimension, int x, int y, int z, int radius) { }

    public record PlayerView(UUID id, String name, String dimension, int entityId,
                             boolean isolated, boolean spectator, double x, double y, double z,
                             double soundHalo, Set<Anchor> anchors) {
        public PlayerView {
            anchors = Set.copyOf(anchors);
        }
    }

    public boolean hiddenPlayer(UUID observer, UUID subject) {
        if (observer.equals(subject)) return false;
        PlayerView a = players.get(observer);
        PlayerView b = players.get(subject);
        if (a == null || b == null || !a.isolated || !b.isolated || a.spectator || b.spectator
                || !a.dimension.equals(b.dimension)) return false;
        for (Anchor anchor : a.anchors) {
            if (b.anchors.contains(anchor)) return false;
        }
        return true;
    }

    public boolean hiddenEntity(UUID observer, int id) {
        PlayerView view = players.get(observer);
        if (view == null) return false;
        UUID owner = owners.get(new EntityKey(view.dimension, id));
        return owner != null && hiddenPlayer(observer, owner);
    }

    public boolean hiddenName(UUID observer, String name) {
        for (PlayerView player : players.values()) {
            if (player.name.equals(name)) return hiddenPlayer(observer, player.id);
        }
        return false;
    }

    /** Same positional-sound heuristic as before; no live entity lookup on Netty. */
    public boolean hiddenSound(UUID observer, double x, double y, double z) {
        PlayerView view = players.get(observer);
        if (view == null || !view.isolated) return false;
        double radiusSquared = view.soundHalo * view.soundHalo;
        for (PlayerView other : players.values()) {
            if (!hiddenPlayer(observer, other.id)) continue;
            double dx = other.x - x;
            double dy = other.y - y;
            double dz = other.z - z;
            if (dx * dx + dy * dy + dz * dz <= radiusSquared) return true;
        }
        return false;
    }
}

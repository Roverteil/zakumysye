package com.example.backrooms.world.level0.seclusion;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Players emitted into this connection's ordered outbound stream, not ChunkMap.seenBy intentions.
 * Netty writes, server reads. A successful Add precedes any dependent projectile on the same stream;
 * this is not a remote-client acknowledgement. Transport failure still requires disconnect/retracking.
 */
public final class SeclusionClientEntities {
    private final Map<SeclusionSnapshot.EntityKey, UUID> players = new ConcurrentHashMap<>();

    public void added(String dimension, int id, UUID uuid) {
        players.put(new SeclusionSnapshot.EntityKey(dimension, id), uuid);
    }

    public void removed(String dimension, int id) {
        players.remove(new SeclusionSnapshot.EntityKey(dimension, id));
    }

    public boolean knows(String dimension, int id, UUID uuid) {
        return uuid.equals(players.get(new SeclusionSnapshot.EntityKey(dimension, id)));
    }

    public boolean knows(String dimension, int id) {
        return players.containsKey(new SeclusionSnapshot.EntityKey(dimension, id));
    }

    public void clear() {
        players.clear();
    }
}

package com.example.backrooms.seclusion;

import com.example.backrooms.world.level0.seclusion.SeclusionPairState;
import com.example.backrooms.world.level0.seclusion.SeclusionSnapshot;
import com.example.backrooms.world.level0.seclusion.SeclusionTeamLease;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** No Minecraft bootstrap needed. Run with -ea or without it; checks are never disabled. */
public final class SeclusionStateTest {
    static final UUID A = new UUID(0, 1);
    static final UUID B = new UUID(0, 2);
    static final UUID C = new UUID(0, 3);
    static final String LEVEL = "backrooms:level0";
    static final String ICY = "backrooms:icy_rooms";

    public static void main(String[] args) {
        snapshot();
        pairs();
        restoration();
        System.out.println("SeclusionStateTest PASS");
    }

    static SeclusionSnapshot.PlayerView player(UUID id, String dim, boolean spectator,
                                               Set<SeclusionSnapshot.Anchor> anchors) {
        return new SeclusionSnapshot.PlayerView(id, id.equals(A) ? "Alice" : "Bob", dim,
                id.equals(A) ? 10 : 20, true, spectator, 8, 32, 8, 16, anchors);
    }

    static SeclusionSnapshot isolated() {
        return new SeclusionSnapshot(Map.of(A, player(A, LEVEL, false, Set.of()),
                B, player(B, LEVEL, false, Set.of())), Map.of(
                new SeclusionSnapshot.EntityKey(LEVEL, 10), A,
                new SeclusionSnapshot.EntityKey(LEVEL, 20), B,
                new SeclusionSnapshot.EntityKey(LEVEL, 30), B));
    }

    private static void snapshot() {
        SeclusionSnapshot snapshot = isolated();
        check(snapshot.hiddenPlayer(A, B) && snapshot.hiddenPlayer(B, A), "symmetric isolation");
        check(!snapshot.hiddenPlayer(A, A), "self visible");
        check(snapshot.hiddenEntity(A, 20) && snapshot.hiddenEntity(A, 30), "player and projectile owner");
        check(!snapshot.hiddenEntity(A, 10) && !snapshot.hiddenEntity(A, 999), "self / unrelated entity");
        check(snapshot.hiddenSound(A, 8, 32, 8), "hidden sound in halo");
        check(!snapshot.hiddenSound(A, 100, 32, 100), "distant sound");
        check(snapshot.hiddenName(A, "Bob"), "team-name lookup");
        var anchor = new SeclusionSnapshot.Anchor(LEVEL, 0, 31, 0, 1);
        Set<SeclusionSnapshot.Anchor> mutableAnchors = new HashSet<>(Set.of(anchor));
        Map<UUID, SeclusionSnapshot.PlayerView> players = new HashMap<>();
        players.put(A, player(A, LEVEL, false, mutableAnchors));
        players.put(B, player(B, LEVEL, false, Set.of(anchor)));
        Map<SeclusionSnapshot.EntityKey, UUID> owners = new HashMap<>();
        owners.put(new SeclusionSnapshot.EntityKey(LEVEL, 30), B);
        var copied = new SeclusionSnapshot(players, owners);
        players.clear();
        owners.clear();
        mutableAnchors.clear();
        check(!copied.hiddenPlayer(A, B), "deep defensive copy of anchor set and maps");
        check(copied.owners().size() == 1, "owner map copied");
        try {
            copied.players().clear();
            throw new AssertionError("snapshot exposed mutable map");
        } catch (UnsupportedOperationException expected) { }
        var cross = new SeclusionSnapshot(Map.of(A, player(A, LEVEL, false, Set.of()),
                B, player(B, ICY, false, Set.of())), Map.of());
        check(!cross.hiddenPlayer(A, B), "dimension bypass");
        var spectator = new SeclusionSnapshot(Map.of(A, player(A, LEVEL, false, Set.of()),
                B, player(B, LEVEL, true, Set.of())), Map.of());
        check(!spectator.hiddenPlayer(A, B) && !spectator.hiddenPlayer(B, A), "spectator bypass");
    }

    private static void pairs() {
        SeclusionPairState state = new SeclusionPairState();
        check(state.put(LEVEL, A, B, false) == null, "first observation must reconcile");
        state.put(ICY, A, C, false);
        state.retain(ICY, Set.of());
        check(Boolean.FALSE.equals(state.put(LEVEL, B, A, true)), "other dimension sweep preserves baseline");
        state.removePlayer(A);
        check(state.put(LEVEL, A, B, false) == null, "logout removes pair");
        state.clear();
        check(state.put(LEVEL, A, B, false) == null, "server lifecycle resets baseline");
    }

    private static void restoration() {
        var lease = new SeclusionTeamLease("admins", "br_s1");
        check("admins".equals(lease.restore("br_s1")), "restore original team");
        check("event".equals(lease.restore("event")), "new external assignment wins");
        check(lease.restore(null) == null, "external leave wins");
        check("event".equals(lease.observe("event").restore("br_s1")), "remember external change during isolation");
        check(new SeclusionTeamLease(null, "br_s1").restore("br_s1") == null, "restore no team");
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

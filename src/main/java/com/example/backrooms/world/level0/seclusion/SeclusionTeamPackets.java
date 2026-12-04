package com.example.backrooms.world.level0.seclusion;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Per-channel client team mirror; used only on that channel's event loop. */
public final class SeclusionTeamPackets {
    private final Map<String, Set<String>> members = new HashMap<>();

    /** A reinjected handler has no proof of the old client mirror. Replace authoritatively, even then. */
    public static Packet<?> authoritativeRefresh(ClientboundSetPlayerTeamPacket packet) {
        return SeclusionPackets.bundle(List.of(SeclusionPackets.team(packet, 1, List.of()), packet));
    }

    public Packet<?> filter(ClientboundSetPlayerTeamPacket packet, SeclusionSnapshot view, UUID observer) {
        String name = packet.getName();
        int method = SeclusionPackets.teamMethod(packet);
        if (method == 1) {
            // Cleanup must not depend on the observer's *new* team or visibility.
            members.remove(name);
            return packet;
        }
        if (method == 2) return packet; // Definitions/parameters never disappear behind a visibility filter.

        Set<String> old = members.get(name);
        List<String> kept = new ArrayList<>();
        for (String member : packet.getPlayers()) {
            if (method == 4 ? old != null && old.contains(member) : !view.hiddenName(observer, member)) {
                kept.add(member);
            }
        }
        if (method == 4) {
            if (old != null) old.removeAll(kept);
            return kept.isEmpty() ? null : SeclusionPackets.team(packet, method, kept);
        }
        if (method == 0) {
            boolean replace = old != null;
            members.put(name, new HashSet<>());
            addMembers(name, kept);
            Packet<?> created = SeclusionPackets.team(packet, 0, kept);
            // A full resync is a replacement, not a second ADD over stale membership.
            return replace ? SeclusionPackets.bundle(List.of(
                    SeclusionPackets.team(packet, 1, List.of()), created)) : created;
        }
        // CREATE is always passed, including teams with no visible members. JOIN therefore has a definition.
        if (kept.isEmpty()) return null;
        addMembers(name, kept);
        return SeclusionPackets.team(packet, 3, kept);
    }

    private void addMembers(String name, List<String> added) {
        for (Set<String> existing : members.values()) existing.removeAll(added);
        members.computeIfAbsent(name, key -> new HashSet<>()).addAll(added);
    }
}

package com.example.backrooms.world.level0.seclusion;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Temporary scoreboard leases, with a small player-NBT journal for crash/restart recovery. */
public final class SeclusionTeams {
    private static final String JOURNAL = "backrooms:seclusion_team";
    private static final String MARKER = "backrooms:seclusion";
    private final Map<String, String> groupNames = new HashMap<>();

    public void assign(Scoreboard board, ServerPlayer player, String group, boolean solo) {
        assign(board, player.getScoreboardName(), player.getPersistentData(), group, solo);
    }

    /** Also usable by the no-server test harness with a real Scoreboard and a serialized player journal. */
    public void assign(Scoreboard board, String player, CompoundTag persistent, String group, boolean solo) {
        PlayerTeam current = board.getPlayersTeam(player);
        SeclusionTeamLease lease = read(persistent);
        // An admin may have changed the team while isolated. Remember that newer assignment.
        String original = lease == null ? name(current) : lease.observe(name(current)).original();
        PlayerTeam wanted = team(board, group, solo);
        write(persistent, new SeclusionTeamLease(original, wanted.getName()));
        if (current != wanted) board.addPlayerToTeam(player, wanted);
    }

    public void restore(Scoreboard board, ServerPlayer player) {
        restore(board, player.getScoreboardName(), player.getPersistentData());
    }

    public void restore(Scoreboard board, String player, CompoundTag persistent) {
        SeclusionTeamLease lease = read(persistent);
        PlayerTeam current = board.getPlayersTeam(player);
        // Unmarked legacy br_* teams are ambiguous. Never guess that a user-owned team can be erased.
        if (lease == null) return;
        String restored = lease.restore(name(current));
        if (!Objects.equals(restored, name(current))) {
            // Do not resurrect a deleted admin team, or overwrite a newer external assignment.
            if (current != null) board.removePlayerFromTeam(player, current);
            PlayerTeam previous = restored == null ? null : board.getPlayerTeam(restored);
            if (previous != null) board.addPlayerToTeam(player, previous);
        }
        persistent.remove(JOURNAL);
    }

    public static void copyJournal(ServerPlayer original, ServerPlayer replacement) {
        if (original.getPersistentData().contains(JOURNAL, Tag.TAG_COMPOUND)) {
            replacement.getPersistentData().put(JOURNAL, original.getPersistentData().getCompound(JOURNAL).copy());
        }
    }

    public void removeEmpty(Scoreboard board) {
        for (PlayerTeam team : new ArrayList<>(board.getPlayerTeams())) {
            if (managed(team) && team.getPlayers().isEmpty()) board.removePlayerTeam(team);
        }
        groupNames.values().removeIf(name -> board.getPlayerTeam(name) == null);
    }

    public void clear() {
        groupNames.clear();
    }

    private PlayerTeam team(Scoreboard board, String group, boolean solo) {
        String cached = groupNames.get(group);
        PlayerTeam team = cached == null ? null : board.getPlayerTeam(cached);
        if (team == null || !managed(team)) {
            String stem = "br_s" + Integer.toHexString(group.hashCode());
            String name = stem;
            int suffix = 0;
            // Never take over an existing user/other-group team, even on a hash collision.
            while (board.getPlayerTeam(name) != null) name = stem + Integer.toHexString(++suffix);
            team = board.addPlayerTeam(name);
            team.setDisplayName(Component.literal(MARKER));
            groupNames.put(group, name);
        }
        if (team.getCollisionRule() != Team.CollisionRule.PUSH_OTHER_TEAMS) {
            team.setCollisionRule(Team.CollisionRule.PUSH_OTHER_TEAMS);
        }
        Team.Visibility visibility = solo ? Team.Visibility.NEVER : Team.Visibility.ALWAYS;
        if (team.getNameTagVisibility() != visibility) team.setNameTagVisibility(visibility);
        return team;
    }

    private static boolean managed(PlayerTeam team) {
        return team.getName().startsWith("br_s") && MARKER.equals(team.getDisplayName().getString());
    }

    private static String name(PlayerTeam team) {
        return team == null ? null : team.getName();
    }

    private static SeclusionTeamLease read(CompoundTag persistent) {
        if (!persistent.contains(JOURNAL, Tag.TAG_COMPOUND)) return null;
        CompoundTag tag = persistent.getCompound(JOURNAL);
        return new SeclusionTeamLease(tag.contains("original", Tag.TAG_STRING) ? tag.getString("original") : null,
                tag.getString("managed"));
    }

    private static void write(CompoundTag persistent, SeclusionTeamLease lease) {
        CompoundTag tag = new CompoundTag();
        if (lease.original() != null) tag.putString("original", lease.original());
        tag.putString("managed", lease.managed());
        persistent.put(JOURNAL, tag);
    }
}

package com.example.backrooms.seclusion;

import com.example.backrooms.world.level0.seclusion.SeclusionTeams;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import static com.example.backrooms.seclusion.SeclusionStateTest.check;

/** Real scoreboard/NBT lease integration without constructing a live MinecraftServer or mock player. */
public final class SeclusionTeamsTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Scoreboard board = new Scoreboard();
        PlayerTeam admins = board.addPlayerTeam("admins");
        PlayerTeam event = board.addPlayerTeam("event");
        board.addPlayerToTeam("Alice", admins);
        CompoundTag journal = new CompoundTag();
        SeclusionTeams leases = new SeclusionTeams();
        leases.assign(board, "Alice", journal, "level0|solo-A", true);
        PlayerTeam solo = board.getPlayersTeam("Alice");
        check(solo != admins && solo.getCollisionRule() == Team.CollisionRule.PUSH_OTHER_TEAMS
                && solo.getNameTagVisibility() == Team.Visibility.NEVER, "isolation collision policy");
        // Multiple group changes must not replace the original admin backup with a temporary team.
        leases.assign(board, "Alice", journal, "level0|anchor-1", false);
        leases.assign(board, "Alice", journal, "level0|anchor-2", false);
        leases.restore(board, "Alice", journal);
        check(board.getPlayersTeam("Alice") == admins && journal.isEmpty(), "restored original after group changes");

        leases.assign(board, "Alice", journal, "level0|solo-A", true);
        CompoundTag savedJournal = journal.copy();
        leases.clear();
        SeclusionTeams restarted = new SeclusionTeams();
        restarted.restore(board, "Alice", savedJournal);
        check(board.getPlayersTeam("Alice") == admins && savedJournal.isEmpty(), "serialized journal survives helper restart");

        journal = new CompoundTag();
        leases.assign(board, "Alice", journal, "level0|solo-A", true);
        board.addPlayerToTeam("Alice", event);
        leases.restore(board, "Alice", journal);
        check(board.getPlayersTeam("Alice") == event, "external assignment is not overwritten on exit");

        leases.assign(board, "Alice", journal, "level0|solo-A", true);
        board.addPlayerToTeam("Alice", admins);
        leases.assign(board, "Alice", journal, "level0|anchor-2", false);
        leases.restore(board, "Alice", journal);
        check(board.getPlayersTeam("Alice") == admins, "external assignment remembered at next isolation pass");

        leases.assign(board, "Alice", journal, "level0|solo-A", true);
        board.removePlayerTeam(admins);
        leases.restore(board, "Alice", journal);
        check(board.getPlayersTeam("Alice") == null && board.getPlayerTeam("admins") == null,
                "deleted original team is not resurrected");

        leases.assign(board, "Alice", journal, "level0|solo-A", true);
        board.removePlayerFromTeam("Alice");
        leases.restore(board, "Alice", journal);
        check(board.getPlayersTeam("Alice") == null, "explicit external leave is preserved");

        // Java String hash collisions must not merge unrelated seclusion groups.
        leases.assign(board, "Alice", new CompoundTag(), "Aa", true);
        leases.assign(board, "Bob", new CompoundTag(), "BB", true);
        check(board.getPlayersTeam("Alice") != board.getPlayersTeam("Bob"), "hash collisions allocate separate teams");
        PlayerTeam user = board.addPlayerTeam("br_custom");
        PlayerTeam ambiguousLegacy = board.addPlayerTeam("br_sdeadbeef");
        board.addPlayerToTeam("Carol", ambiguousLegacy);
        leases.restore(board, "Carol", new CompoundTag());
        leases.removeEmpty(board);
        check(board.getPlayerTeam(user.getName()) == user, "empty user br_* team not deleted");
        check(board.getPlayersTeam("Carol") == ambiguousLegacy, "unmarked legacy-style team not guessed/deleted");
        System.out.println("SeclusionTeamsTest PASS");
    }
}

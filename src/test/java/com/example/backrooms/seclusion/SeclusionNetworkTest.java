package com.example.backrooms.seclusion;

import com.example.backrooms.world.level0.Level0SeclusionNetFilter;
import com.example.backrooms.world.level0.seclusion.SeclusionPackets;
import com.example.backrooms.world.level0.seclusion.SeclusionSnapshot;
import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.RemoteChatSession;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.GameType;
import net.minecraft.world.entity.player.ProfilePublicKey;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Instant;
import java.security.KeyPairGenerator;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.backrooms.seclusion.SeclusionStateTest.*;

/** Exercises the real 1.20.1 packet codecs and Netty outbound pipeline, not a mock transport. */
public final class SeclusionNetworkTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        infoAndBundles();
        packetIdsAndPassengers();
        promisesAndSnapshotUpdates();
        teamLifecycle();
        signedChatIdentity();
        relativePairingBase();
        System.out.println("SeclusionNetworkTest PASS");
    }

    private static ClientboundPlayerInfoUpdatePacket info(boolean listed) {
        var entries = List.of(
                new ClientboundPlayerInfoUpdatePacket.Entry(A, new GameProfile(A, "Alice"), listed, 7,
                        GameType.CREATIVE, Component.literal("A"), null),
                new ClientboundPlayerInfoUpdatePacket.Entry(B, new GameProfile(B, "Bob"), listed, 42,
                        GameType.ADVENTURE, Component.literal("B"), null));
        return SeclusionPackets.playerInfo(EnumSet.allOf(ClientboundPlayerInfoUpdatePacket.Action.class), entries);
    }

    private static void infoAndBundles() {
        var state = new AtomicReference<>(isolated());
        EmbeddedChannel channel = new EmbeddedChannel(new Level0SeclusionNetFilter(state, A));
        try {
            ClientboundPlayerInfoUpdatePacket original = info(true);
            channel.writeOutbound(original);
            ClientboundPlayerInfoUpdatePacket result = channel.readOutbound();
            check(result != original && original.entries().get(1).listed(), "broadcast packet not mutated");
            check(result.actions().equals(EnumSet.allOf(ClientboundPlayerInfoUpdatePacket.Action.class)), "full init retained");
            check(result.entries().size() == 2 && result.entries().get(0).listed() && !result.entries().get(1).listed(),
                    "profiles retained; only hidden listed=false");
            check(result.entries().get(1).gameMode() == GameType.ADVENTURE
                    && result.entries().get(1).latency() == 42
                    && "B".equals(result.entries().get(1).displayName().getString()), "other entry fields retained");
            ClientboundKeepAlivePacket keepAlive = new ClientboundKeepAlivePacket(123);
            Packet<?> nested = SeclusionPackets.bundle(List.of(
                    new ClientboundMoveEntityPacket.Pos(30, (short) 1, (short) 2, (short) 3, false), keepAlive));
            channel.writeOutbound(SeclusionPackets.bundle(List.of(original, nested)));
            ClientboundBundlePacket bundle = channel.readOutbound();
            List<Packet<?>> children = new ArrayList<>();
            bundle.subPackets().forEach(children::add);
            check(children.size() == 2 && children.get(1) == keepAlive, "nested bundle filtered and flattened");
            check(children.stream().noneMatch(ClientboundMoveEntityPacket.class::isInstance), "hidden projectile removed from bundle");
            var remove = new ClientboundPlayerInfoRemovePacket(List.of(B));
            channel.writeOutbound(remove);
            check(channel.readOutbound() == remove, "real logout info removal passes");
            var infoOnly = SeclusionPackets.playerInfo(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.INITIALIZE_CHAT),
                    original.entries());
            channel.writeOutbound(infoOnly);
            check(channel.readOutbound() == infoOnly, "chat session updates pass for hidden profiles");
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    private static void promisesAndSnapshotUpdates() {
        var state = new AtomicReference<>(isolated());
        EmbeddedChannel channel = new EmbeddedChannel(new Level0SeclusionNetFilter(state, A));
        try {
            var move = new ClientboundMoveEntityPacket.PosRot(20, (short) 1, (short) 2, (short) 3,
                    (byte) 4, (byte) 5, false);
            check(SeclusionPackets.leadingEntityId(move) == 20, "mapping-independent move id");
            ChannelPromise promise = channel.newPromise();
            int[] completions = {0};
            promise.addListener(future -> completions[0]++);
            channel.pipeline().writeAndFlush(move, promise);
            channel.runPendingTasks();
            check(promise.isSuccess() && completions[0] == 1 && channel.readOutbound() == null,
                    "suppression completes promise once");
            ChannelPromise empty = channel.newPromise();
            channel.pipeline().writeAndFlush(SeclusionPackets.bundle(List.of(move)), empty);
            check(empty.isSuccess() && channel.readOutbound() == null, "empty bundle suppressed successfully");
            var spawn = SeclusionPackets.withBuffer(buffer -> {
                buffer.writeVarInt(20);
                buffer.writeUUID(B);
                buffer.writeDouble(8);
                buffer.writeDouble(32);
                buffer.writeDouble(8);
                buffer.writeByte(0);
                buffer.writeByte(0);
                return new ClientboundAddPlayerPacket(buffer);
            });
            channel.writeOutbound(spawn);
            check(channel.readOutbound() == null, "hidden add suppressed");
            var filter = channel.pipeline().get(Level0SeclusionNetFilter.class);
            var dropped = filter.drainSuppressedAdds();
            check(dropped.size() == 1 && dropped.get(0).entityUuid().equals(B)
                    && dropped.get(0).key().dimension().equals(LEVEL)
                    && filter.drainSuppressedAdds().isEmpty(), "dropped spawn handoff drained once");
            state.set(SeclusionSnapshot.EMPTY);
            channel.writeOutbound(move);
            check(channel.readOutbound() == move, "atomic snapshot update / disabled policy");
            var owners = Map.of(new SeclusionSnapshot.EntityKey(LEVEL, 20), B);
            var otherObserver = new AtomicReference<>(new SeclusionSnapshot(Map.of(
                    A, player(A, ICY, false, Set.of()), B, player(B, LEVEL, false, Set.of())), owners));
            EmbeddedChannel second = new EmbeddedChannel(new Level0SeclusionNetFilter(otherObserver, A));
            try {
                second.writeOutbound(move);
                check(second.readOutbound() == move, "entity ids are dimension-scoped");
            } finally { second.finishAndReleaseAll(); }
        } finally { channel.finishAndReleaseAll(); }
    }

    private static void packetIdsAndPassengers() {
        EmbeddedChannel channel = new EmbeddedChannel(new Level0SeclusionNetFilter(new AtomicReference<>(isolated()), A));
        try {
            var head = SeclusionPackets.withBuffer(buffer -> {
                buffer.writeVarInt(20);
                buffer.writeByte(64);
                return new ClientboundRotateHeadPacket(buffer);
            });
            var event = SeclusionPackets.withBuffer(buffer -> {
                buffer.writeInt(20);
                buffer.writeByte(2);
                return new ClientboundEntityEventPacket(buffer);
            });
            var removeEffect = SeclusionPackets.withBuffer(buffer -> {
                buffer.writeVarInt(20);
                buffer.writeVarInt(1);
                return new ClientboundRemoveMobEffectPacket(buffer);
            });
            for (Packet<?> packet : List.of(head, event, removeEffect, new ClientboundHurtAnimationPacket(20, 90),
                    new ClientboundMoveEntityPacket.Rot(20, (byte) 0, (byte) 0, false))) {
                channel.writeOutbound(packet);
                check(channel.readOutbound() == null, "mapping-safe hidden packet " + packet.getClass().getSimpleName());
            }
            var passengers = SeclusionPackets.withBuffer(buffer -> {
                buffer.writeVarInt(99);
                buffer.writeVarIntArray(new int[]{10, 20, 30});
                return new ClientboundSetPassengersPacket(buffer);
            });
            channel.writeOutbound(passengers);
            ClientboundSetPassengersPacket filtered = channel.readOutbound();
            check(java.util.Arrays.equals(filtered.getPassengers(), new int[]{10})
                    && passengers.getPassengers().length == 3, "passengers filtered without mutating broadcast");
            var remove = new ClientboundRemoveEntitiesPacket(20, 30);
            channel.writeOutbound(remove);
            check(channel.readOutbound() == remove, "entity cleanup always passes");
            // Rewrites in an outer bundle may synthesize a team REMOVE+CREATE bundle. No nested wire delimiters.
            Scoreboard board = new Scoreboard();
            PlayerTeam team = board.addPlayerTeam("test_nested");
            var create = ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true);
            channel.writeOutbound(create);
            channel.readOutbound();
            channel.writeOutbound(SeclusionPackets.bundle(List.of(create, new ClientboundKeepAlivePacket(1))));
            ClientboundBundlePacket result = channel.readOutbound();
            List<Packet<?>> flat = new ArrayList<>();
            result.subPackets().forEach(flat::add);
            check(flat.size() == 3 && flat.stream().noneMatch(ClientboundBundlePacket.class::isInstance),
                    "synthesized nested team bundle flattened");
        } finally { channel.finishAndReleaseAll(); }
    }

    private static void teamLifecycle() {
        var state = new AtomicReference<>(isolated());
        EmbeddedChannel channel = new EmbeddedChannel(new Level0SeclusionNetFilter(state, A));
        Scoreboard board = new Scoreboard();
        PlayerTeam team = board.addPlayerTeam("br_test");
        board.addPlayerToTeam("Bob", team);
        Scoreboard client = new Scoreboard();
        try {
            channel.writeOutbound(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
            ClientboundSetPlayerTeamPacket create = channel.readOutbound();
            check(create.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.ADD && create.getPlayers().isEmpty(),
                    "hidden team definition is still created without hidden member");
            applyTeam(client, create);
            state.set(SeclusionSnapshot.EMPTY);
            channel.writeOutbound(ClientboundSetPlayerTeamPacket.createPlayerPacket(team, "Bob", ClientboundSetPlayerTeamPacket.Action.ADD));
            ClientboundSetPlayerTeamPacket join = channel.readOutbound();
            check(join.getPlayers().contains("Bob"), "later visible member joins known definition");
            applyTeam(client, join);
            state.set(isolated());
            channel.writeOutbound(ClientboundSetPlayerTeamPacket.createPlayerPacket(team, "Bob", ClientboundSetPlayerTeamPacket.Action.REMOVE));
            ClientboundSetPlayerTeamPacket leave = channel.readOutbound();
            check(leave.getPlayers().contains("Bob"), "cleanup passes even after member becomes hidden");
            applyTeam(client, leave);
            channel.writeOutbound(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
            ClientboundBundlePacket replacement = channel.readOutbound();
            check(replacement.subPackets().iterator().next() instanceof ClientboundSetPlayerTeamPacket,
                    "full refresh replaces known team instead of retaining stale membership");
            applyTeam(client, replacement);
            channel.writeOutbound(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
            ClientboundSetPlayerTeamPacket removed = channel.readOutbound();
            check(removed.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE, "team deletion always passes");
            applyTeam(client, removed);
            check(client.getPlayerTeam("br_test") == null && client.getPlayersTeam("Bob") == null,
                    "client scoreboard lifecycle fully cleaned");
        } finally { channel.finishAndReleaseAll(); }
    }

    private static void signedChatIdentity() {
        try {
            var key = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPublic();
            var chat = new RemoteChatSession.Data(new java.util.UUID(7, 8),
                    new ProfilePublicKey.Data(Instant.parse("2030-01-01T00:00:00Z"), key, new byte[]{1, 2, 3}));
            var entry = new ClientboundPlayerInfoUpdatePacket.Entry(B, new GameProfile(B, "Bob"), true,
                    20, GameType.SURVIVAL, null, chat);
            var actions = EnumSet.allOf(ClientboundPlayerInfoUpdatePacket.Action.class);
            var original = SeclusionPackets.playerInfo(actions, List.of(entry));
            EmbeddedChannel channel = new EmbeddedChannel(new Level0SeclusionNetFilter(new AtomicReference<>(isolated()), A));
            try {
                channel.writeOutbound(original);
                ClientboundPlayerInfoUpdatePacket filtered = channel.readOutbound();
                var result = filtered.entries().get(0);
                check(!result.listed() && B.equals(result.profileId()) && "Bob".equals(result.profile().getName()),
                        "hidden signed profile retained");
                check(chat.sessionId().equals(result.chatSession().sessionId())
                        && java.util.Arrays.equals(key.getEncoded(), result.chatSession().profilePublicKey().key().getEncoded())
                        && java.util.Arrays.equals(chat.profilePublicKey().keySignature(),
                        result.chatSession().profilePublicKey().keySignature()), "chat session/key/signature unchanged by listing rewrite");
                // PlayerChat is deliberately not transformed, regardless of hidden sender UUID.
                var message = new ClientboundPlayerChatPacket(B, 0, null,
                        new net.minecraft.network.chat.SignedMessageBody.Packed("hello", Instant.now(), 0,
                                new net.minecraft.network.chat.LastSeenMessages.Packed(List.of())),
                        null, net.minecraft.network.chat.FilterMask.PASS_THROUGH,
                        new net.minecraft.network.chat.ChatType.BoundNetwork(0, Component.literal("Bob"), null));
                channel.writeOutbound(message);
                check(channel.readOutbound() == message, "signed player-chat packet passes untouched");
            } finally { channel.finishAndReleaseAll(); }
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new AssertionError(exception);
        }
    }

    private static void relativePairingBase() {
        var base = new net.minecraft.world.phys.Vec3(12.125, 32, -8.25);
        var delta = new ClientboundMoveEntityPacket.Pos(20, (short) 1536, (short) 0, (short) -2048, true);
        var packet = SeclusionPackets.pairingBase(20, base, (byte) 64, (byte) 16, true);
        check(packet.getId() == 20 && packet.getX() == base.x && packet.getZ() == base.z,
                "synthetic pairing uses vanilla broadcast base, not current entity position");
        var clientCodec = new VecDeltaCodec();
        clientCodec.setBase(new net.minecraft.world.phys.Vec3(packet.getX(), packet.getY(), packet.getZ()));
        var decoded = clientCodec.decode(delta.getXa(), delta.getYa(), delta.getZa());
        check(decoded.equals(new net.minecraft.world.phys.Vec3(12.5, 32, -8.75)),
                "next vanilla relative update has no double movement offset");
    }

    /** Mirrors ClientPacketListener's membership operations; catches REMOVE from the wrong/unknown team. */
    private static void applyTeam(Scoreboard client, Packet<?> packet) {
        if (packet instanceof ClientboundBundlePacket bundle) {
            bundle.subPackets().forEach(child -> applyTeam(client, child));
            return;
        }
        ClientboundSetPlayerTeamPacket update = (ClientboundSetPlayerTeamPacket) packet;
        PlayerTeam team = update.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.ADD
                ? client.addPlayerTeam(update.getName()) : client.getPlayerTeam(update.getName());
        check(team != null, "no update of unknown client team");
        if (update.getPlayerAction() == ClientboundSetPlayerTeamPacket.Action.ADD) {
            update.getPlayers().forEach(member -> client.addPlayerToTeam(member, team));
        } else if (update.getPlayerAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) {
            update.getPlayers().forEach(member -> client.removePlayerFromTeam(member, team));
        }
        if (update.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) client.removePlayerTeam(team);
    }
}

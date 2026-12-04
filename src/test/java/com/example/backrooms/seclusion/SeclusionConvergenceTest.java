package com.example.backrooms.seclusion;

import com.example.backrooms.world.level0.Level0SeclusionNetFilter;
import com.example.backrooms.world.level0.seclusion.SeclusionListingState;
import com.example.backrooms.world.level0.seclusion.SeclusionPackets;
import com.example.backrooms.world.level0.seclusion.SeclusionSnapshot;
import com.example.backrooms.world.level0.seclusion.SeclusionTeamPackets;
import com.example.backrooms.world.level0.seclusion.SeclusionTrackingOrder;
import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.SharedConstants;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.PacketBundlePacker;
import net.minecraft.network.PacketBundleUnpacker;
import net.minecraft.network.protocol.BundlerInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.backrooms.seclusion.SeclusionStateTest.*;

/** Temporal regressions: final client state after delayed writes/feedback, not just packet codec equality. */
public final class SeclusionConvergenceTest {
    private static final UUID HOOK = new UUID(0, 16);

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        delayedListingConvergesWithoutEntities();
        ownerBeforeHookDespiteBuckets();
        optionalOwnerProjectileAndRespawnHistory();
        reinjectedHistoryClearedOnFirstDimensionChange();
        reinjectionReplacesExistingMembers();
        expandedBundleBoundaryAndCompletion();
        System.out.println("SeclusionConvergenceTest PASS");
    }

    private static ClientboundPlayerInfoUpdatePacket listing(boolean listed) {
        var entry = new ClientboundPlayerInfoUpdatePacket.Entry(B, new GameProfile(B, "Bob"), listed,
                0, GameType.SURVIVAL, null, null);
        return SeclusionPackets.playerInfo(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED), List.of(entry));
    }

    private static ClientboundAddPlayerPacket addPlayer(int id, UUID uuid) {
        return SeclusionPackets.withBuffer(buffer -> {
            buffer.writeVarInt(id);
            buffer.writeUUID(uuid);
            buffer.writeDouble(0);
            buffer.writeDouble(32);
            buffer.writeDouble(0);
            buffer.writeByte(0);
            buffer.writeByte(0);
            return new ClientboundAddPlayerPacket(buffer);
        });
    }

    private static void delayedListingConvergesWithoutEntities() {
        AtomicReference<SeclusionSnapshot> snapshot = new AtomicReference<>(isolated());
        Level0SeclusionNetFilter filter = new Level0SeclusionNetFilter(snapshot, A);
        DelayedWrites delayed = new DelayedWrites();
        EmbeddedChannel channel = new EmbeddedChannel(filter, delayed);
        SeclusionListingState server = new SeclusionListingState(); // The same state machine used by Service.
        ClientState client = new ClientState();
        Scoreboard source = new Scoreboard();
        PlayerTeam team = source.addPlayerTeam("T");
        source.addPlayerToTeam("Bob", team);
        try {
            // Initial hidden intention and applied client state; there are deliberately no tracked entities.
            check(Boolean.FALSE.equals(server.reconcile(A, Set.of(B), id -> true).get(B)), "initial hide");
            channel.writeOutbound(listing(false));
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(!client.listed, "client initially unlisted");

            // Service intends show and advances its baseline, while Connection's writes remain queued.
            snapshot.set(SeclusionSnapshot.EMPTY);
            Map<UUID, Boolean> show = server.reconcile(A, Set.of(B), id -> false);
            check(Boolean.TRUE.equals(show.get(B)), "show intention queued");
            channel.writeOutbound(listing(show.get(B)));
            channel.writeOutbound(SeclusionTeamPackets.authoritativeRefresh(
                    ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true)));

            // Actual Netty execution observes a newer hidden snapshot, rewriting true -> false.
            snapshot.set(isolated());
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(!client.listed && client.scoreboard.getPlayersTeam("Bob") == null, "queued show actually written hidden");
            check(filter.drainSuppressedAdds().isEmpty(), "scenario has no entity tracking feedback");

            // Latest state is visible again, equal to the old server baseline. Feedback MUST force repair.
            snapshot.set(SeclusionSnapshot.EMPTY);
            List<UUID> dirty = filter.drainRewrittenListings();
            check(dirty.equals(List.of(B)), "actual listing rewrite reported");
            dirty.forEach(subject -> server.rewritten(A, subject));
            Map<UUID, Boolean> repairs = server.reconcile(A, Set.of(B), id -> false);
            check(Boolean.TRUE.equals(repairs.get(B)), "rewrite forces listing repair despite equal visible baseline");
            channel.writeOutbound(listing(repairs.get(B)));
            // Like Service, every forced listing repair also requests an authoritative team refresh.
            channel.writeOutbound(SeclusionTeamPackets.authoritativeRefresh(
                    ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true)));
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(client.listed && client.scoreboard.getPlayersTeam("Bob") != null,
                    "eventual convergence: listed=true and team membership restored, without tracked entities");
            check(filter.drainRewrittenListings().isEmpty()
                    && server.reconcile(A, Set.of(B), id -> false).isEmpty(), "repair reaches a stable fixed point");

            // A forced repair while STILL hidden must send explicit false and then stop producing work.
            snapshot.set(isolated());
            channel.writeOutbound(listing(true));
            delayed.releaseAll();
            applyOutbound(channel, client);
            filter.drainRewrittenListings().forEach(subject -> server.rewritten(A, subject));
            Map<UUID, Boolean> hiddenRepair = server.reconcile(A, Set.of(B), id -> true);
            check(Boolean.FALSE.equals(hiddenRepair.get(B)), "repair uses latest hidden policy, not unconditional show");
            channel.writeOutbound(listing(hiddenRepair.get(B)));
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(!client.listed && filter.drainRewrittenListings().isEmpty()
                    && server.reconcile(A, Set.of(B), id -> true).isEmpty(), "hidden repair terminates without rewrite loop");
        } finally { delayed.releaseAll(); channel.finishAndReleaseAll(); }
    }

    private static SeclusionSnapshot hookSnapshot() {
        var observer = player(A, LEVEL, false, Set.of());
        var owner = new SeclusionSnapshot.PlayerView(B, "Bob", LEVEL, 15, true, false,
                0, 32, 0, 16, Set.of());
        return new SeclusionSnapshot(Map.of(A, observer, B, owner), Map.of(
                new SeclusionSnapshot.EntityKey(LEVEL, 15), B,
                new SeclusionSnapshot.EntityKey(LEVEL, 16), B));
    }

    private static SeclusionSnapshot visibleHookSnapshot() {
        SeclusionSnapshot hidden = hookSnapshot();
        Map<UUID, SeclusionSnapshot.PlayerView> players = new HashMap<>();
        hidden.players().forEach((id, p) -> players.put(id, new SeclusionSnapshot.PlayerView(id, p.name(),
                p.dimension(), p.entityId(), false, p.spectator(), p.x(), p.y(), p.z(), p.soundHalo(), p.anchors())));
        return new SeclusionSnapshot(players, hidden.owners());
    }

    private record Subject(int id, boolean player, UUID uuid) { }

    private static void ownerBeforeHookDespiteBuckets() {
        var snapshot = new AtomicReference<>(hookSnapshot());
        var filter = new Level0SeclusionNetFilter(snapshot, A);
        DelayedWrites delayed = new DelayedWrites();
        EmbeddedChannel channel = new EmbeddedChannel(filter, delayed);
        ClientState client = new ClientState();
        Subject owner = new Subject(15, true, B);
        Subject hook = new Subject(16, false, HOOK);
        var hookAdd = new ClientboundAddEntityPacket(16, HOOK, 0, 32, 0, 0, 0,
                EntityType.FISHING_BOBBER, 15, Vec3.ZERO, 0);
        Map<Integer, Subject> tracked = new HashMap<>();
        tracked.put(15, owner);
        tracked.put(16, hook);
        check(tracked.values().iterator().next().id == 16, "fixture really has reverse HashMap bucket order");
        try {
            // Initial hidden spawns; the client knows neither, even though both are tracked on the server.
            channel.writeOutbound(SeclusionPackets.bundle(List.of(addPlayer(15, B), hookAdd)));
            delayed.releaseAll();
            applyOutbound(channel, client);
            filter.drainSuppressedAdds();
            snapshot.set(visibleHookSnapshot()); // visibility returns; identities/owners remain in the snapshot

            // Even a wrongly ordered external Add is deferred, never sent to a client lacking owner 15.
            channel.writeOutbound(hookAdd);
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(client.entities.isEmpty() && filter.drainSuppressedAdds().size() == 1,
                    "hook deferred while owner Add is unknown despite tracking membership");

            List<Subject> ordered = SeclusionTrackingOrder.playersFirst(tracked.values(), Subject::player, Subject::id);
            check(ordered.equals(List.of(owner, hook)), "production repair ordering is owner players then projectiles");
            for (Subject subject : ordered) {
                if (subject.player) channel.writeOutbound(addPlayer(subject.id, subject.uuid));
                else if (SeclusionTrackingOrder.mandatoryOwnerReady(A, B, filter.clientKnowsPlayer(LEVEL, 15, B))) {
                    channel.writeOutbound(hookAdd);
                }
            }
            // Add was only queued. Do not treat successful sendPairing()/seenBy as client owner knowledge.
            check(!filter.clientKnowsPlayer(LEVEL, 15, B), "queued owner is not yet paired in outbound stream");
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(client.entities.containsKey(15) && !client.entities.containsKey(16), "first pass restores only owner");
            check(SeclusionTrackingOrder.mandatoryOwnerReady(A, B, filter.clientKnowsPlayer(LEVEL, 15, B)), "next pass sees emitted owner");
            channel.writeOutbound(hookAdd);
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(client.entities.keySet().equals(Set.of(15, 16)), "hook converges after owner, never killed for missing owner");

            channel.writeOutbound(new ClientboundRemoveEntitiesPacket(15, 16));
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(!filter.clientKnowsPlayer(LEVEL, 15, B), "remove invalidates owner knowledge");
            channel.writeOutbound(hookAdd);
            delayed.releaseAll();
            applyOutbound(channel, client);
            check(client.entities.isEmpty(), "hook deferred again after actual owner removal");
        } finally { delayed.releaseAll(); channel.finishAndReleaseAll(); }
    }

    private static SeclusionSnapshot distantOwnerSnapshot(String dimension) {
        boolean isolated = dimension.equals(LEVEL);
        // Enabled Level 0 uses the spectator bypass for a visible distant owner; Overworld is not isolated.
        var observer = new SeclusionSnapshot.PlayerView(A, "Alice", dimension, 10, isolated, isolated,
                0, 32, 0, 16, Set.of());
        var owner = new SeclusionSnapshot.PlayerView(B, "Bob", dimension, 15, isolated, false,
                10000, 32, 10000, 16, Set.of());
        return new SeclusionSnapshot(Map.of(A, observer, B, owner), Map.of(
                new SeclusionSnapshot.EntityKey(dimension, 15), B,
                new SeclusionSnapshot.EntityKey(dimension, 16), B,
                new SeclusionSnapshot.EntityKey(dimension, 17), B));
    }

    private static ClientboundRespawnPacket respawn(String dimension, byte keep) {
        return new ClientboundRespawnPacket(
                net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION_TYPE,
                        new net.minecraft.resources.ResourceLocation("minecraft:overworld")),
                net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        new net.minecraft.resources.ResourceLocation(dimension)),
                0, GameType.SURVIVAL, null, false, false, keep, java.util.Optional.empty(), 0);
    }

    private static void optionalOwnerProjectileAndRespawnHistory() {
        for (String dimension : List.of(LEVEL, "minecraft:overworld")) {
            var snapshot = new AtomicReference<>(distantOwnerSnapshot(dimension));
            var filter = new Level0SeclusionNetFilter(snapshot, A);
            EmbeddedChannel channel = new EmbeddedChannel(filter);
            ClientState client = new ClientState();
            client.dimension = dimension;
            UUID arrowUuid = new UUID(0, 17);
            var arrow = new ClientboundAddEntityPacket(17, arrowUuid, 0, 32, 0, 0, 0,
                    EntityType.ARROW, 15, Vec3.ZERO, 0);
            var hook = new ClientboundAddEntityPacket(16, HOOK, 0, 32, 0, 0, 0,
                    EntityType.FISHING_BOBBER, 15, Vec3.ZERO, 0);
            // Tracking contains only the arriving projectiles, not distant owner 15. No owner is synthesized.
            Map<Integer, Subject> tracked = Map.of(16, new Subject(16, false, HOOK),
                    17, new Subject(17, false, arrowUuid));
            try {
                check(!snapshot.get().hiddenPlayer(A, B) && !filter.clientKnowsPlayer(dimension, 15, B),
                        "online owner visible by policy but absent from client/tracking: " + dimension);
                for (int retry = 0; retry < 2; retry++) {
                    channel.writeOutbound(SeclusionPackets.bundle(List.of(arrow, hook)));
                    applyOutbound(channel, client);
                    check(client.entities.keySet().equals(Set.of(17)) && !tracked.containsKey(15),
                            "optional-owner arrow passes, mandatory-owner hook defers, distant owner never spawned");
                    var dropped = filter.drainSuppressedAdds();
                    check(dropped.size() == 1 && dropped.get(0).key().id() == 16,
                            "only hook is deferred; arrow must not enter permanent suppressed repair state");
                }

                if (dimension.equals(LEVEL)) {
                    channel.writeOutbound(new ClientboundRemoveEntitiesPacket(17));
                    applyOutbound(channel, client);
                    var visible = snapshot.get();
                    var p = visible.players().get(A);
                    Map<UUID, SeclusionSnapshot.PlayerView> hiddenPlayers = new HashMap<>(visible.players());
                    hiddenPlayers.put(A, new SeclusionSnapshot.PlayerView(A, p.name(), p.dimension(), p.entityId(),
                            true, false, p.x(), p.y(), p.z(), p.soundHalo(), p.anchors()));
                    snapshot.set(new SeclusionSnapshot(hiddenPlayers, visible.owners()));
                    channel.writeOutbound(arrow);
                    applyOutbound(channel, client);
                    check(client.entities.isEmpty() && filter.drainSuppressedAdds().size() == 1,
                            "optional owner is not an isolation bypass: hidden shooter's arrow is still filtered");
                    snapshot.set(visible);
                }

                // An actual later owner Add permits the hook, with no change to players-first repair ordering.
                channel.writeOutbound(addPlayer(15, B));
                channel.writeOutbound(arrow);
                channel.writeOutbound(hook);
                applyOutbound(channel, client);
                check(client.entities.keySet().equals(Set.of(15, 16, 17)), "hook resumes after a real owner Add");

                for (byte keep : new byte[]{0, ClientboundRespawnPacket.KEEP_ALL_DATA}) {
                    channel.writeOutbound(respawn(dimension, keep));
                    applyOutbound(channel, client);
                    check(filter.clientKnowsPlayer(dimension, 15, B) && client.entities.containsKey(15),
                            "same-dimension respawn preserves other player history for keep=" + keep);
                    channel.writeOutbound(hook);
                    applyOutbound(channel, client);
                    check(client.entities.containsKey(16) && filter.drainSuppressedAdds().isEmpty(),
                            "same-dimension respawn does not unnecessarily defer hook/re-pair owner");
                }

                String nextDimension = dimension.equals(LEVEL) ? "minecraft:overworld" : LEVEL;
                snapshot.set(distantOwnerSnapshot(nextDimension));
                channel.writeOutbound(respawn(nextDimension, ClientboundRespawnPacket.KEEP_ALL_DATA));
                applyOutbound(channel, client);
                check(!filter.clientKnowsPlayer(dimension, 15, B)
                        && !filter.clientKnowsPlayer(nextDimension, 15, B) && client.entities.isEmpty(),
                        "dimension-changing respawn clears old ClientLevel player history");
                channel.writeOutbound(SeclusionPackets.bundle(List.of(arrow, hook)));
                applyOutbound(channel, client);
                check(client.entities.keySet().equals(Set.of(17)), "after dimension change arrow still passes; hook waits for new owner Add");
            } finally { channel.finishAndReleaseAll(); }
        }
    }

    private static void reinjectedHistoryClearedOnFirstDimensionChange() {
        var snapshot = new AtomicReference<>(distantOwnerSnapshot(LEVEL));
        var filter = new Level0SeclusionNetFilter(snapshot, A); // no Login packet: reinjected handler
        EmbeddedChannel channel = new EmbeddedChannel(filter);
        try {
            channel.writeOutbound(addPlayer(15, B));
            channel.readOutbound();
            check(filter.clientKnowsPlayer(LEVEL, 15, B), "reinjection remembers level of emitted Add");
            snapshot.set(distantOwnerSnapshot("minecraft:overworld"));
            channel.writeOutbound(respawn("minecraft:overworld", ClientboundRespawnPacket.KEEP_ALL_DATA));
            channel.readOutbound();
            check(!filter.clientKnowsPlayer(LEVEL, 15, B),
                    "first dimension change clears remembered level despite already updated server snapshot");
        } finally { channel.finishAndReleaseAll(); }
    }

    private static void reinjectionReplacesExistingMembers() {
        var snapshot = new AtomicReference<>(SeclusionSnapshot.EMPTY);
        EmbeddedChannel channel = new EmbeddedChannel(new Level0SeclusionNetFilter(snapshot, A));
        ClientState client = new ClientState();
        Scoreboard source = new Scoreboard();
        PlayerTeam team = source.addPlayerTeam("T");
        source.addPlayerToTeam("Bob", team);
        try {
            var create = ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true);
            channel.writeOutbound(create);
            applyOutbound(channel, client);
            check(client.scoreboard.getPlayersTeam("Bob") != null, "pre-existing client membership");
            channel.pipeline().replace(Level0SeclusionNetFilter.class, "replacement",
                    new Level0SeclusionNetFilter(snapshot, A));
            snapshot.set(isolated());
            channel.writeOutbound(SeclusionTeamPackets.authoritativeRefresh(create));
            applyOutbound(channel, client);
            check(client.scoreboard.getPlayerTeam("T") != null && client.scoreboard.getPlayersTeam("Bob") == null,
                    "reinjected empty mirror authoritatively clears old hidden member");

            PlayerTeam fresh = source.addPlayerTeam("fresh");
            int before = client.unknownRemoves;
            channel.writeOutbound(SeclusionTeamPackets.authoritativeRefresh(
                    ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(fresh, true)));
            applyOutbound(channel, client);
            check(client.unknownRemoves == before + 1 && client.scoreboard.getPlayerTeam("fresh") != null,
                    "unknown REMOVE is a harmless no-op before CREATE, matching vanilla handler");
        } finally { channel.finishAndReleaseAll(); }
    }

    private static void expandedBundleBoundaryAndCompletion() {
        for (int size : new int[]{4095, 4096}) {
            boundary(size, -1);
            boundary(size, 0);
            if (size == 4096) boundary(size, 1);
        }
        // Prove the harness actually enforces vanilla's limit instead of accepting arbitrary Java bundles.
        EmbeddedChannel encoder = new EmbeddedChannel(new PacketBundleUnpacker(PacketFlow.CLIENTBOUND));
        EmbeddedChannel decoder = new EmbeddedChannel(new PacketBundlePacker(PacketFlow.CLIENTBOUND));
        encoder.attr(BundlerInfo.BUNDLER_PROVIDER).set(ConnectionProtocol.PLAY);
        decoder.attr(BundlerInfo.BUNDLER_PROVIDER).set(ConnectionProtocol.PLAY);
        boolean rejected = false;
        try {
            List<Packet<?>> illegal = new ArrayList<>();
            for (int i = 0; i < 4097; i++) illegal.add(new ClientboundKeepAlivePacket(i));
            encoder.writeOutbound(SeclusionPackets.bundle(illegal));
            for (Object wire; (wire = encoder.readOutbound()) != null;) decoder.writeInbound(wire);
        } catch (io.netty.handler.codec.DecoderException expected) {
            rejected = true;
        } finally {
            encoder.finishAndReleaseAll();
            decoder.finishAndReleaseAll();
        }
        check(rejected, "negative control: vanilla decoder rejects unsplit 4097 packets");
    }

    private static void boundary(int inputSize, int failedFragment) {
        DelayedCompletions transport = new DelayedCompletions();
        var filter = new Level0SeclusionNetFilter(new AtomicReference<>(SeclusionSnapshot.EMPTY), A);
        EmbeddedChannel channel = new EmbeddedChannel(transport, filter);
        Scoreboard board = new Scoreboard();
        PlayerTeam team = board.addPlayerTeam("known");
        try {
            var create = ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true);
            channel.writeOutbound(create);
            transport.releaseAll();
            channel.readOutbound(); // make this team known to the filter
            List<Packet<?>> input = new ArrayList<>();
            input.add(create); // expands into REMOVE+CREATE
            for (int i = 1; i < inputSize; i++) input.add(new ClientboundKeepAlivePacket(i));
            ChannelPromise original = channel.newPromise();
            int[] completions = {0};
            original.addListener(future -> completions[0]++);
            channel.pipeline().writeAndFlush(SeclusionPackets.bundle(input), original);
            check(!original.isDone(), "parent cannot complete before transport child writes");
            int expected = inputSize == 4096 ? 2 : 1;
            check(transport.pending.size() == expected, "expanded bundle split at 4096 boundary");
            if (expected == 2) {
                // The wire is still FIFO; completion notifications need not be. The parent waits for both.
                transport.complete(1, failedFragment == 1 ? new IOException("fragment failed") : null);
                check(!original.isDone(), "parent waits for ALL fragments, not just last");
                transport.complete(0, failedFragment == 0 ? new IOException("fragment failed") : null);
            } else transport.complete(0, failedFragment == 0 ? new IOException("fragment failed") : null);
            channel.runPendingTasks();
            check(original.isDone() && original.isSuccess() == (failedFragment < 0) && completions[0] == 1,
                    "aggregate parent completes once and preserves fragment failure");
            List<Packet<?>> fragments = new ArrayList<>();
            for (Object out; (out = channel.readOutbound()) != null;) fragments.add((Packet<?>) out);
            if (failedFragment < 0) {
                List<Packet<?>> decoded = vanillaBundleRoundTrip(fragments);
                List<Packet<?>> flat = new ArrayList<>();
                for (Packet<?> part : decoded) {
                    List<Packet<?>> children = new ArrayList<>();
                    ((ClientboundBundlePacket) part).subPackets().forEach(children::add);
                    check(children.size() <= 4096, "every decoded vanilla bundle is legal");
                    flat.addAll(children);
                }
                check(flat.size() == inputSize + 1, "no expansion packets lost or duplicated");
                check(((ClientboundSetPlayerTeamPacket) flat.get(0)).getTeamAction()
                        == ClientboundSetPlayerTeamPacket.Action.REMOVE, "cleanup keeps stream position");
                for (int i = 2; i < flat.size(); i++) {
                    check(((ClientboundKeepAlivePacket) flat.get(i)).getId() == i - 1, "packet order preserved across splits");
                }
            }
        } finally { transport.releaseAll(); channel.finishAndReleaseAll(); }
    }

    /** Actual vanilla bundle packer rejects a 4097-child bundle; this is not just counting a Java list. */
    private static List<Packet<?>> vanillaBundleRoundTrip(List<Packet<?>> fragments) {
        EmbeddedChannel outbound = new EmbeddedChannel(new PacketBundleUnpacker(PacketFlow.CLIENTBOUND));
        EmbeddedChannel inbound = new EmbeddedChannel(new PacketBundlePacker(PacketFlow.CLIENTBOUND));
        outbound.attr(BundlerInfo.BUNDLER_PROVIDER).set(ConnectionProtocol.PLAY);
        inbound.attr(BundlerInfo.BUNDLER_PROVIDER).set(ConnectionProtocol.PLAY);
        List<Packet<?>> result = new ArrayList<>();
        try {
            for (Packet<?> fragment : fragments) {
                outbound.writeOutbound(fragment);
                for (Object wire; (wire = outbound.readOutbound()) != null;) inbound.writeInbound(wire);
                for (Object decoded; (decoded = inbound.readInbound()) != null;) result.add((Packet<?>) decoded);
            }
            return result;
        } finally { outbound.finishAndReleaseAll(); inbound.finishAndReleaseAll(); }
    }

    private static void applyOutbound(EmbeddedChannel channel, ClientState state) {
        for (Object packet; (packet = channel.readOutbound()) != null;) state.apply((Packet<?>) packet);
    }

    /** Relevant client effects: strict mandatory hook owner; actual Scoreboard membership operations. */
    private static final class ClientState {
        final Scoreboard scoreboard = new Scoreboard();
        final Map<Integer, UUID> entities = new HashMap<>();
        String dimension;
        boolean listed = true;
        int unknownRemoves;

        void apply(Packet<?> packet) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(this::apply);
            } else if (packet instanceof ClientboundPlayerInfoUpdatePacket info) {
                for (var entry : info.entries()) if (entry.profileId().equals(B)) listed = entry.listed();
            } else if (packet instanceof ClientboundAddPlayerPacket add) {
                entities.put(add.getEntityId(), add.getPlayerId());
            } else if (packet instanceof ClientboundAddEntityPacket add) {
                if (add.getType() == EntityType.FISHING_BOBBER) {
                    check(entities.containsKey(add.getData()), "client would kill hook: player owner absent");
                }
                entities.put(add.getId(), add.getUUID());
            } else if (packet instanceof ClientboundRemoveEntitiesPacket remove) {
                remove.getEntityIds().forEach((int id) -> entities.remove(id));
            } else if (packet instanceof ClientboundRespawnPacket respawn) {
                String next = respawn.getDimension().location().toString();
                if (dimension != null && !dimension.equals(next)) entities.clear();
                dimension = next;
            } else if (packet instanceof ClientboundSetPlayerTeamPacket update) {
                PlayerTeam team = update.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.ADD
                        ? scoreboard.addPlayerTeam(update.getName()) : scoreboard.getPlayerTeam(update.getName());
                if (team == null && update.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) {
                    unknownRemoves++;
                    return; // Vanilla ClientPacketListener warns then returns; no disconnect or mutation.
                }
                check(team != null, "unknown team update");
                if (update.getPlayerAction() == ClientboundSetPlayerTeamPacket.Action.ADD) {
                    update.getPlayers().forEach(member -> scoreboard.addPlayerToTeam(member, team));
                } else if (update.getPlayerAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) {
                    update.getPlayers().forEach(member -> scoreboard.removePlayerFromTeam(member, team));
                }
                if (update.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) scoreboard.removePlayerTeam(team);
            }
        }
    }

    private static final class DelayedWrites extends ChannelDuplexHandler {
        final List<Pending> pending = new ArrayList<>();
        record Pending(ChannelHandlerContext context, Object message, ChannelPromise promise) { }

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            pending.add(new Pending(context, message, promise));
        }

        void complete(int index, Throwable failure) {
            Pending write = pending.remove(index);
            if (failure == null) write.context.writeAndFlush(write.message, write.promise);
            else write.promise.tryFailure(failure);
        }

        void releaseAll() {
            while (!pending.isEmpty()) complete(0, null);
        }
    }

    /** Keep delivery FIFO, but delay completion callbacks to test the parent's ALL/ANY contract separately. */
    private static final class DelayedCompletions extends ChannelDuplexHandler {
        final List<ChannelPromise> pending = new ArrayList<>();

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            pending.add(promise);
            context.write(message, context.newPromise());
        }

        void complete(int index, Throwable failure) {
            ChannelPromise promise = pending.remove(index);
            if (failure == null) promise.trySuccess();
            else promise.tryFailure(failure);
        }

        void releaseAll() {
            while (!pending.isEmpty()) complete(0, null);
        }
    }
}

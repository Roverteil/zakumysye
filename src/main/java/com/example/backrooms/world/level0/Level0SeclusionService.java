package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.level0.seclusion.SeclusionPairState;
import com.example.backrooms.world.level0.seclusion.SeclusionSnapshot;
import com.example.backrooms.world.level0.seclusion.SeclusionTeams;
import com.example.backrooms.world.level0.seclusion.SeclusionTrackingAccess;
import com.example.backrooms.world.level0.seclusion.SeclusionPackets;
import com.example.backrooms.world.level0.seclusion.SeclusionListingState;
import com.example.backrooms.world.level0.seclusion.SeclusionTeamPackets;
import com.example.backrooms.world.level0.seclusion.SeclusionTrackingOrder;
import io.netty.channel.Channel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Players in an enabled Backrooms dimension can see/interact with one another only in a common anchor.
 * Spectators bypass isolation. Server callbacks own every live-world access; channel handlers receive
 * immutable snapshots. TAB listing is independent of PlayerInfo/chat identity.
 */
public class Level0SeclusionService {
    public static final boolean SECLUSION_ENABLED = true;
    private static MinecraftServer activeServer;
    // A new holder per server: an old channel can never observe the next world's snapshot.
    private static AtomicReference<SeclusionSnapshot> snapshots = new AtomicReference<>(SeclusionSnapshot.EMPTY);
    private static final SeclusionPairState pairs = new SeclusionPairState();
    private static final SeclusionTeams teams = new SeclusionTeams();
    private static final Map<ResourceKey<Level>, Long> lastRun = new HashMap<>();
    private static final Map<UUID, Map<Integer, Tracked>> tracked = new HashMap<>();
    private static final Map<SeclusionSnapshot.EntityKey, Entity> entities = new HashMap<>();
    private static final Map<UUID, ServerPlayer> joining = new HashMap<>();
    private static final Set<UUID> leaving = new HashSet<>();
    private static final Set<UUID> scoreboardRefresh = new HashSet<>();
    private static final SeclusionListingState listings = new SeclusionListingState();
    private static final Set<UUID> injectionPending = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> injectionWarnings = ConcurrentHashMap.newKeySet();
    private static boolean trackingAccessFailed;

    private static final class Tracked {
        final String dimension;
        final UUID entityUuid;
        boolean suppressed;

        Tracked(Entity entity, boolean suppressed) {
            this.dimension = dimension(entity.level());
            this.entityUuid = entity.getUUID();
            this.suppressed = suppressed;
        }
    }

    private static String dimension(Level level) {
        return level.dimension().location().toString();
    }

    private static void requireServerThread(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Seclusion world access outside server thread");
    }

    private static void attach(MinecraftServer server) {
        requireServerThread(server);
        if (activeServer == server) return;
        clearRuntime();
        activeServer = server;
    }

    private static void clearRuntime() {
        snapshots.set(SeclusionSnapshot.EMPTY);
        snapshots = new AtomicReference<>(SeclusionSnapshot.EMPTY);
        pairs.clear();
        teams.clear();
        lastRun.clear();
        tracked.clear();
        entities.clear();
        joining.clear();
        leaving.clear();
        scoreboardRefresh.clear();
        listings.clear();
        injectionPending.clear();
        injectionWarnings.clear();
        trackingAccessFailed = false;
        activeServer = null;
    }

    public static boolean isEnabledFor(ServerLevel level) {
        return SECLUSION_ENABLED && BackroomsConfig.isModEnabled()
                && ModDimensions.styleFor(level.dimension()) != null
                && BackroomsConfig.levelForDimension(level.dimension()).seclusionEnabled;
    }

    static boolean isIsolatedIn(ServerLevel level) {
        return isEnabledFor(level);
    }

    public static boolean hasCommonAnchor(ServerLevel level, ServerPlayer a, ServerPlayer b) {
        requireServerThread(level.getServer());
        if (a == b) return true;
        if (a.serverLevel() != level || b.serverLevel() != level) return false;
        for (var anchor : Level0SaveData.get(level).anchorEntries()) {
            if (contains(anchor, a) && contains(anchor, b)) return true;
        }
        return false;
    }

    private static boolean contains(Level0SaveData.AnchorEntry anchor, ServerPlayer player) {
        int dx = (player.getBlockX() >> 4) - (anchor.pos().getX() >> 4);
        int dz = (player.getBlockZ() >> 4) - (anchor.pos().getZ() >> 4);
        return Math.abs(dx) <= anchor.radiusChunks() && Math.abs(dz) <= anchor.radiusChunks();
    }

    public static List<Level0SaveData.AnchorEntry> containingAnchors(ServerLevel level, ServerPlayer player) {
        requireServerThread(level.getServer());
        return Level0SaveData.get(level).anchorEntries().stream().filter(anchor -> contains(anchor, player)).toList();
    }

    public static boolean isVisible(MinecraftServer server, ServerPlayer a, ServerPlayer b) {
        requireServerThread(server);
        return a == b || a.serverLevel() != b.serverLevel() || !isEnabledFor(a.serverLevel())
                || a.isSpectator() || b.isSpectator() || hasCommonAnchor(a.serverLevel(), a, b);
    }

    private static boolean anyEnabled(MinecraftServer server) {
        for (var key : ModDimensions.ALIASES.values()) {
            ServerLevel level = server.getLevel(key);
            if (level != null && isEnabledFor(level)) return true;
        }
        return false;
    }

    private static List<ServerPlayer> online(MinecraftServer server) {
        Map<UUID, ServerPlayer> players = new HashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) players.put(player.getUUID(), player);
        players.putAll(joining);
        leaving.forEach(players::remove);
        return new ArrayList<>(players.values());
    }

    /** Snapshot construction never runs on a channel thread, even for owner resolution or SavedData lookup. */
    private static void publish(MinecraftServer server) {
        requireServerThread(server);
        Map<UUID, SeclusionSnapshot.PlayerView> players = new HashMap<>();
        Map<SeclusionSnapshot.EntityKey, UUID> owners = new HashMap<>();
        Map<ServerLevel, List<Level0SaveData.AnchorEntry>> anchors = new HashMap<>();
        for (ServerPlayer player : online(server)) {
            ServerLevel level = player.serverLevel();
            boolean isolated = isEnabledFor(level);
            Set<SeclusionSnapshot.Anchor> in = new HashSet<>();
            String dim = dimension(level);
            if (isolated) {
                for (var anchor : anchors.computeIfAbsent(level, key -> Level0SaveData.get(key).anchorEntries())) {
                    if (contains(anchor, player)) {
                        BlockPos pos = anchor.pos();
                        in.add(new SeclusionSnapshot.Anchor(dim, pos.getX(), pos.getY(), pos.getZ(), anchor.radiusChunks()));
                    }
                }
            }
            players.put(player.getUUID(), new SeclusionSnapshot.PlayerView(player.getUUID(),
                    player.getScoreboardName(), dim, player.getId(), isolated, player.isSpectator(),
                    player.getX(), player.getY(), player.getZ(), isolated
                    ? BackroomsConfig.levelForDimension(level.dimension()).seclusionSoundHalo : 0, in));
            owners.put(new SeclusionSnapshot.EntityKey(dim, player.getId()), player.getUUID());
        }
        entities.entrySet().removeIf(entry -> entry.getValue().isRemoved()
                || !entry.getKey().dimension().equals(dimension(entry.getValue().level())));
        for (var entry : entities.entrySet()) {
            if (entry.getValue() instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer owner) {
                owners.put(entry.getKey(), owner.getUUID());
            }
        }
        snapshots.set(new SeclusionSnapshot(players, owners));
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        attach(event.getServer());
        publish(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        if (activeServer != event.getServer()) return;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            teams.restore(event.getServer().getScoreboard(), player);
            eject(player);
        }
        teams.removeEmpty(event.getServer().getScoreboard());
        clearRuntime();
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        if (activeServer == event.getServer()) clearRuntime();
    }

    /** Forge fires this after setting the login dimension, but before initial scoreboard and PlayerInfo. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onEarlyLogin(OnDatapackSyncEvent event) {
        ServerPlayer player = event.getPlayer();
        if (player == null) return; // /reload, not login
        MinecraftServer server = player.getServer();
        if (server == null) return;
        attach(server);
        if (!anyEnabled(server)) {
            teams.restore(server.getScoreboard(), player); // Recover a journal left by an earlier enabled run.
            return;
        }
        joining.put(player.getUUID(), player);
        leaving.remove(player.getUUID());
        publish(server);
        ensureInjected(server, player);
    }

    @SubscribeEvent
    public void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MinecraftServer server = player.getServer();
        if (server == null) return;
        attach(server);
        joining.remove(player.getUUID());
        leaving.remove(player.getUUID());
        publish(server);
        if (!anyEnabled(server)) {
            teams.restore(server.getScoreboard(), player);
            return;
        }
        ensureInjected(server, player);
        lastRun.clear();
        reconcile(server); // First observation also hides any state sent before a late/fallback injection.
        // Re-seed definitions for a replacement handler as well as first login, without spawning far entities.
        scoreboardRefresh.add(player.getUUID());
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.getServer() != activeServer) return;
        MinecraftServer server = player.getServer();
        teams.restore(server.getScoreboard(), player); // Forge logout event precedes player-data save.
        leaving.add(player.getUUID());
        joining.remove(player.getUUID());
        tracked.remove(player.getUUID());
        tracked.values().forEach(map -> map.remove(player.getId()));
        pairs.removePlayer(player.getUUID());
        scoreboardRefresh.remove(player.getUUID());
        listings.removePlayer(player.getUUID());
        injectionWarnings.remove(player.getUUID());
        publish(server);
        eject(player);
    }

    @SubscribeEvent
    public void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        changedPlayer(player);
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        changedPlayer(player);
    }

    @SubscribeEvent
    public void onClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer original && event.getEntity() instanceof ServerPlayer replacement) {
            SeclusionTeams.copyJournal(original, replacement);
        }
    }

    private static void changedPlayer(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        attach(server);
        pairs.removePlayer(player.getUUID());
        publish(server);
        if (!anyEnabled(server)) {
            teams.restore(server.getScoreboard(), player);
            return;
        }
        ensureInjected(server, player);
        lastRun.clear();
        reconcile(server);
        scoreboardRefresh.add(player.getUUID()); // Re-evaluate the changed observer's filtered memberships.
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.isCanceled()) return;
        MinecraftServer server = level.getServer();
        if (!server.isSameThread() || activeServer != server || !anyEnabled(server)) return;
        Entity entity = event.getEntity();
        if (entity instanceof ServerPlayer player) {
            joining.put(player.getUUID(), player); // Includes replacement players before their tracking starts.
            publish(server);
        } else if (entity instanceof Projectile) {
            entities.put(new SeclusionSnapshot.EntityKey(dimension(level), entity.getId()), entity);
            // Bulk loading projectile NBT may run off-thread; StartTracking republishes before repairing
            // the pair. On the normal server-thread spawn path, publish before vanilla queues its Add.
            publish(server);
        } else return;
    }

    @SubscribeEvent
    public void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || activeServer != level.getServer()
                || !level.getServer().isSameThread()) return;
        Entity entity = event.getEntity();
        entities.remove(new SeclusionSnapshot.EntityKey(dimension(level), entity.getId()), entity);
        if (entity instanceof ServerPlayer) {
            joining.remove(entity.getUUID(), entity);
            tracked.remove(entity.getUUID());
            pairs.removePlayer(entity.getUUID());
        }
        for (Map<Integer, Tracked> subjects : tracked.values()) subjects.remove(entity.getId());
    }

    /** Start/StopTracking are the authority for pairing; distance alone is not proof of vanilla tracking. */
    @SubscribeEvent
    public void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer observer) || observer.getServer() != activeServer) return;
        Entity subject = event.getTarget();
        MinecraftServer server = observer.getServer();
        requireServerThread(server);
        if (!anyEnabled(server)) return;
        if (!(subject instanceof ServerPlayer) && !(subject instanceof Projectile)) return;
        if (subject instanceof Projectile) {
            entities.put(new SeclusionSnapshot.EntityKey(dimension(subject.level()), subject.getId()), subject);
        }
        // Pairing events can be numerous during a login. Players are already snapshotted by the join
        // hook; only a newly introduced projectile owner requires a complete re-publication here.
        if (subject instanceof Projectile || !snapshots.get().players().containsKey(observer.getUUID())
                || subject instanceof ServerPlayer player && !snapshots.get().players().containsKey(player.getUUID())) {
            publish(server);
        }
        boolean hidden = snapshots.get().hiddenEntity(observer.getUUID(), subject.getId());
        tracked.computeIfAbsent(observer.getUUID(), key -> new HashMap<>())
                .put(subject.getId(), new Tracked(subject, hidden));
        if (hidden) observer.connection.send(new ClientboundRemoveEntitiesPacket(subject.getId()));
    }

    @SubscribeEvent
    public void onStopTracking(PlayerEvent.StopTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer observer) || observer.getServer() != activeServer) return;
        requireServerThread(observer.getServer());
        Map<Integer, Tracked> subjects = tracked.get(observer.getUUID());
        if (subjects != null) {
            subjects.remove(event.getTarget().getId());
            if (subjects.isEmpty()) tracked.remove(observer.getUUID());
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isRunning()) return;
        attach(server);
        // Respawn/dimension joins have reached PlayerList by END; no unbounded retention of joining players.
        joining.clear();
        leaving.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        publish(server);
        boolean enabled = anyEnabled(server);
        if (enabled) {
            for (ServerPlayer player : online(server)) ensureInjected(server, player);
        }
        if (!enabled && tracked.isEmpty() && listings.isEmpty()) {
            for (ServerPlayer player : online(server)) teams.restore(server.getScoreboard(), player);
            teams.removeEmpty(server.getScoreboard());
            return;
        }
        drainOutboundFeedback(server);
        reconcile(server);
        flushScoreboards(server);
    }

    private static void reconcile(MinecraftServer server) {
        requireServerThread(server);
        long tick = server.getTickCount();
        boolean due = false;
        for (var dim : ModDimensions.ALIASES.values()) {
            ServerLevel level = server.getLevel(dim);
            if (level == null) continue;
            long interval = Math.max(1, BackroomsConfig.levelForDimension(dim).seclusionIntervalTicks);
            Long last = lastRun.get(dim);
            if (last != null && tick >= last && tick - last < interval) continue;
            due = true;
            lastRun.put(dim, tick);
            reconcilePairs(server, level);
            reconcileTracking(server, dimension(level));
        }
        // Restore visibility/listing of pairs that are no longer in the same isolated dimension.
        for (ServerPlayer player : online(server)) {
            if (!isEnabledFor(player.serverLevel()) || player.isSpectator()) {
                teams.restore(server.getScoreboard(), player);
            }
        }
        teams.removeEmpty(server.getScoreboard());
        // Outbound rewrites require repairs even when neither a dimension timer nor a pair changed.
        reconcileGlobalTabs(server);
        if (!due) return;
        // Tracking repairs after an exit also apply in normal dimensions; they never create new track pairs.
        for (ServerLevel level : server.getAllLevels()) {
            if (ModDimensions.styleFor(level.dimension()) == null) reconcileTracking(server, dimension(level));
        }
    }

    private static void drainOutboundFeedback(MinecraftServer server) {
        for (ServerPlayer observer : online(server)) {
            if (observer.connection == null) continue;
            Channel channel = observer.connection.connection.channel();
            if (channel == null) continue;
            var handler = channel.pipeline().get(Level0SeclusionNetFilter.class);
            if (handler == null) continue;
            for (UUID subject : handler.drainRewrittenListings()) {
                listings.rewritten(observer.getUUID(), subject);
                scoreboardRefresh.add(observer.getUUID());
            }
            Map<Integer, Tracked> subjects = tracked.get(observer.getUUID());
            for (var add : handler.drainSuppressedAdds()) {
                Tracked state = subjects == null ? null : subjects.get(add.key().id());
                if (state != null && state.dimension.equals(add.key().dimension())
                        && state.entityUuid.equals(add.entityUuid())) {
                    // Covers a spawn dropped after StartTracking, including a brief visibility change
                    // between reconciliation cycles or while Connection writes were waiting in Netty.
                    state.suppressed = true;
                    lastRun.remove(observer.serverLevel().dimension());
                }
            }
        }
    }

    private static void reconcileGlobalTabs(MinecraftServer server) {
        List<ServerPlayer> players = online(server);
        Set<UUID> alive = new HashSet<>();
        Set<UUID> subjects = new HashSet<>();
        players.forEach(subject -> subjects.add(subject.getUUID()));
        SeclusionSnapshot view = snapshots.get();
        for (ServerPlayer observer : players) {
            alive.add(observer.getUUID());
            Map<UUID, Boolean> repairs = listings.reconcile(observer.getUUID(), subjects,
                    subject -> view.hiddenPlayer(observer.getUUID(), subject));
            for (ServerPlayer subject : players) {
                if (repairs.containsKey(subject.getUUID())) {
                    // Initial profiles/chat sessions come from vanilla's full initializing packet.
                    // On transitions only listing changes; do not reset a live chat message validator.
                    var update = new ClientboundPlayerInfoUpdatePacket(
                            ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED, subject);
                    observer.connection.send(SeclusionPackets.playerInfo(update.actions(), update.entries().stream()
                            .map(entry -> SeclusionPackets.listed(entry, repairs.get(subject.getUUID()))).toList()));
                    scoreboardRefresh.add(observer.getUUID());
                }
            }
        }
        listings.retain(alive);
    }

    private static void reconcilePairs(MinecraftServer server, ServerLevel level) {
        List<ServerPlayer> players = online(server).stream().filter(player -> player.serverLevel() == level).toList();
        String dim = dimension(level);
        Set<SeclusionPairState.Pair> alive = new HashSet<>();
        SeclusionSnapshot view = snapshots.get();
        for (int i = 0; i < players.size(); i++) {
            ServerPlayer a = players.get(i);
            if (isEnabledFor(level) && !a.isSpectator()) {
                String group = groupKey(level, a);
                teams.assign(server.getScoreboard(), a, group, group.contains("|solo-"));
            }
            for (int j = i + 1; j < players.size(); j++) {
                ServerPlayer b = players.get(j);
                boolean visible = !view.hiddenPlayer(a.getUUID(), b.getUUID());
                alive.add(SeclusionPairState.Pair.of(a.getUUID(), b.getUUID()));
                Boolean previous = pairs.put(dim, a.getUUID(), b.getUUID(), visible);
                if (previous == null || previous != visible) {
                    // A first hidden observation must clean pre-existing client entities too.
                    if (!visible) {
                        a.connection.send(new ClientboundRemoveEntitiesPacket(b.getId()));
                        b.connection.send(new ClientboundRemoveEntitiesPacket(a.getId()));
                        markSuppressed(a, b);
                        markSuppressed(b, a);
                    }
                    scoreboardRefresh.add(a.getUUID());
                    scoreboardRefresh.add(b.getUUID());
                }
            }
        }
        pairs.retain(dim, alive);
    }

    private static void markSuppressed(ServerPlayer observer, Entity subject) {
        Map<Integer, Tracked> subjects = tracked.get(observer.getUUID());
        Tracked state = subjects == null ? null : subjects.get(subject.getId());
        if (state != null && state.entityUuid.equals(subject.getUUID())) state.suppressed = true;
    }

    private static void reconcileTracking(MinecraftServer server, String dimension) {
        SeclusionSnapshot view = snapshots.get();
        for (ServerPlayer observer : online(server)) {
            if (!dimension(observer.level()).equals(dimension)) continue;
            Map<Integer, Tracked> subjects = tracked.get(observer.getUUID());
            if (subjects == null) continue;
            List<Map.Entry<Integer, Tracked>> ordered = SeclusionTrackingOrder.playersFirst(
                    new ArrayList<>(subjects.entrySet()), entry ->
                            observer.serverLevel().getEntity(entry.getKey()) instanceof ServerPlayer, Map.Entry::getKey);
            for (var entry : ordered) {
                Tracked state = entry.getValue();
                Entity entity = observer.serverLevel().getEntity(entry.getKey());
                if (entity == null || entity.isRemoved() || !state.dimension.equals(dimension)
                        || !entity.getUUID().equals(state.entityUuid)) {
                    subjects.remove(entry.getKey());
                    continue;
                }
                boolean hidden = view.hiddenEntity(observer.getUUID(), entity.getId());
                if (!hidden && entity instanceof ServerPlayer player && !clientKnowsPlayer(observer, player)) {
                    state.suppressed = true; // A new/replaced handler cannot infer a client Add from seenBy.
                }
                if (hidden && !state.suppressed) {
                    observer.connection.send(new ClientboundRemoveEntitiesPacket(entity.getId()));
                    state.suppressed = true;
                } else if (!hidden && state.suppressed && ownerReady(observer, entity)
                        && inTrackingRange(server, observer, entity)) {
                    if (sendPairing(observer, entity)) state.suppressed = false;
                }
            }
        }
    }

    private static boolean clientKnowsPlayer(ServerPlayer observer, ServerPlayer player) {
        if (observer == player) return true;
        Channel channel = observer.connection.connection.channel();
        var handler = channel == null ? null : channel.pipeline().get(Level0SeclusionNetFilter.class);
        return handler != null && handler.clientKnowsPlayer(dimension(observer.level()), player.getId(), player.getUUID());
    }

    private static boolean ownerReady(ServerPlayer observer, Entity entity) {
        // Optional-owner projectiles (e.g. an arrow from an untracked distant shooter) may be
        // repaired without a client-side owner. Never expand tracking or spawn that distant player.
        if (!(entity instanceof net.minecraft.world.entity.projectile.FishingHook hook)) return true;
        Entity owner = hook.getOwner();
        return owner instanceof ServerPlayer player && SeclusionTrackingOrder.mandatoryOwnerReady(
                observer.getUUID(), player.getUUID(), clientKnowsPlayer(observer, player));
    }

    private static boolean inTrackingRange(MinecraftServer server, ServerPlayer observer, Entity subject) {
        if (subject == observer || subject.level() != observer.level() || !subject.broadcastToPlayer(observer)) return false;
        int range = subject.getType().clientTrackingRange() * 16;
        for (Entity passenger : subject.getIndirectPassengers()) {
            range = Math.max(range, passenger.getType().clientTrackingRange() * 16);
        }
        range = Math.min(server.getScaledTrackingDistance(range), server.getPlayerList().getViewDistance() * 16);
        double dx = observer.getX() - subject.getX();
        double dz = observer.getZ() - subject.getZ();
        return dx * dx + dz * dz <= (double) range * range;
    }

    private static boolean sendPairing(ServerPlayer observer, Entity subject) {
        if (trackingAccessFailed) return false;
        net.minecraft.world.phys.Vec3 base;
        try {
            base = SeclusionTrackingAccess.pairingBase(observer, subject);
        } catch (IllegalStateException failure) {
            trackingAccessFailed = true;
            Level0Log.warn("seclusion: pairing repair disabled for this server; vanilla retracking required: {}", failure);
            return false;
        }
        if (base == null) return false;
        List<Packet<ClientGamePacketListener>> packets = new ArrayList<>();
        // A fresh ServerEntity takes the *current* metadata snapshot without consuming packDirty(),
        // changing ChunkMap.seenBy, or firing duplicate StartTracking/startSeenBy callbacks.
        ServerEntity pairing = new ServerEntity(observer.serverLevel(), subject,
                subject.getType().updateInterval(), subject.getType().trackDeltas(), packet -> { });
        pairing.sendPairingData(observer, packets::add);
        // Vanilla's next relative move is based on its last *broadcast*, not subject.position(). A new Add
        // initializes the client at the latter. Align its codec to the existing tracker without resetting
        // that shared tracker (which would corrupt every other observer's movement stream).
        packets.add(SeclusionPackets.pairingBase(subject.getId(), base,
                (byte) Mth.floor(subject.getYRot() * 256F / 360F),
                (byte) Mth.floor(subject.getXRot() * 256F / 360F), subject.onGround()));
        packets.add(new ClientboundRotateHeadPacket(subject, (byte) Mth.floor(subject.getYHeadRot() * 256F / 360F)));
        if (subject instanceof LivingEntity living) {
            living.getActiveEffects().forEach(effect -> packets.add(new ClientboundUpdateMobEffectPacket(subject.getId(), effect)));
        }
        observer.connection.send(new ClientboundBundlePacket(packets));
        return true;
    }

    static String groupKey(ServerLevel level, ServerPlayer player) {
        var anchors = containingAnchors(level, player);
        String prefix = dimension(level) + "|";
        if (anchors.isEmpty()) return prefix + "solo-" + player.getUUID();
        // Preserve first-anchor grouping; include dimension/Y to avoid unrelated team collisions.
        var first = anchors.stream().min(Comparator
                .comparingInt((Level0SaveData.AnchorEntry entry) -> entry.pos().getX())
                .thenComparingInt(entry -> entry.pos().getZ()).thenComparingInt(entry -> entry.pos().getY())).orElseThrow();
        return prefix + "g-" + first.pos().toShortString() + ":" + first.radiusChunks();
    }

    private static void flushScoreboards(MinecraftServer server) {
        for (ServerPlayer player : online(server)) {
            if (!scoreboardRefresh.remove(player.getUUID())) continue;
            for (var team : server.getScoreboard().getPlayerTeams()) {
                player.connection.send(SeclusionTeamPackets.authoritativeRefresh(
                        net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true)));
            }
        }
    }

    public static void ensureInjected(MinecraftServer server, ServerPlayer player) {
        requireServerThread(server);
        if (!anyEnabled(server) || player.connection == null) return;
        Channel channel = player.connection.connection.channel();
        if (channel == null || !channel.isOpen()) return;
        var holder = snapshots;
        UUID id = player.getUUID();
        // Pipeline operations are ordered ahead of subsequent Connection writes on the same event loop.
        if (channel.pipeline().get(Level0SeclusionNetFilter.HANDLER_NAME) != null || !injectionPending.add(id)) return;
        scoreboardRefresh.add(id);
        // A replaced handler may have had unread rewrite feedback. Its old client listing is unknown,
        // so a fresh injection must repair presentation without trusting the intention baseline either.
        for (ServerPlayer subject : online(server)) listings.rewritten(id, subject.getUUID());
        channel.eventLoop().execute(() -> {
            try {
                if (!channel.isOpen() || channel.pipeline().get(Level0SeclusionNetFilter.HANDLER_NAME) != null) return;
                if (channel.pipeline().get("packet_handler") == null) {
                    if (injectionWarnings.add(id)) Level0Log.warn("seclusion: missing packet_handler for {}", id);
                    return;
                }
                channel.pipeline().addBefore("packet_handler", Level0SeclusionNetFilter.HANDLER_NAME,
                        new Level0SeclusionNetFilter(holder, id));
            } catch (RuntimeException failure) {
                Level0Log.warn("seclusion: pipeline injection failed for {}: {}", id, failure);
                channel.pipeline().fireExceptionCaught(failure);
            } finally {
                injectionPending.remove(id);
            }
        });
    }

    public static void eject(ServerPlayer player) {
        requireServerThread(player.serverLevel().getServer());
        if (player.connection == null) return;
        Channel channel = player.connection.connection.channel();
        if (channel == null || !channel.isOpen()) return;
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(Level0SeclusionNetFilter.HANDLER_NAME) != null) {
                channel.pipeline().remove(Level0SeclusionNetFilter.HANDLER_NAME);
            }
        });
    }

    @SubscribeEvent
    public void onAttackEntity(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer attacker && event.getTarget() instanceof ServerPlayer victim
                && !isVisible(attacker.getServer(), attacker, victim)) event.setCanceled(true);
    }

    @SubscribeEvent
    public void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer victim) {
            ServerPlayer attacker = shooterOf(event.getSource());
            if (attacker != null && !isVisible(victim.getServer(), attacker, victim)) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onLivingDamage(LivingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer victim) {
            ServerPlayer attacker = shooterOf(event.getSource());
            if (attacker != null && !isVisible(victim.getServer(), attacker, victim)) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onProjectileImpact(ProjectileImpactEvent event) {
        if (event.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult hit
                && hit.getEntity() instanceof ServerPlayer victim
                && event.getProjectile().getOwner() instanceof ServerPlayer attacker
                && !isVisible(victim.getServer(), attacker, victim)) {
            event.setImpactResult(ProjectileImpactEvent.ImpactResult.SKIP_ENTITY);
        }
    }

    static ServerPlayer shooterOf(DamageSource source) {
        if (source.getDirectEntity() instanceof ServerPlayer player) return player;
        if (source.getDirectEntity() instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer player) {
            return player;
        }
        return source.getEntity() instanceof ServerPlayer player ? player : null;
    }

    public static String debugState(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        requireServerThread(level.getServer());
        List<String> visible = new ArrayList<>();
        List<String> hidden = new ArrayList<>();
        for (ServerPlayer other : level.players()) {
            if (other != player) (isVisible(level.getServer(), player, other) ? visible : hidden)
                    .add(other.getGameProfile().getName());
        }
        var team = level.getServer().getScoreboard().getPlayersTeam(player.getScoreboardName());
        return "seclusion enabled=" + isEnabledFor(level) + " dim=" + dimension(level)
                + " anchors=" + Level0SaveData.get(level).anchorEntries().size()
                + " my=" + containingAnchors(level, player) + " group=" + groupKey(level, player)
                + " visible=" + visible + " hidden=" + hidden + " team=" + (team == null ? "-" : team.getName());
    }
}

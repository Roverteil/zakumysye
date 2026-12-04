package com.example.backrooms.world.level0;

import com.example.backrooms.world.level0.seclusion.SeclusionPackets;
import com.example.backrooms.world.level0.seclusion.SeclusionSnapshot;
import com.example.backrooms.world.level0.seclusion.SeclusionTeamPackets;
import com.example.backrooms.world.level0.seclusion.SeclusionBundleWriter;
import com.example.backrooms.world.level0.seclusion.SeclusionClientEntities;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

/** Outbound game-packet policy. Netty only sees a published immutable server snapshot, never a live Level. */
public final class Level0SeclusionNetFilter extends ChannelDuplexHandler {
    public static final String HANDLER_NAME = "backrooms-seclusion";
    private final AtomicReference<SeclusionSnapshot> snapshots;
    private final UUID observer;
    private final SeclusionTeamPackets teams = new SeclusionTeamPackets();
    private final Set<SuppressedAdd> suppressedAdds = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedQueue<UUID> rewrittenListings = new ConcurrentLinkedQueue<>();
    private final SeclusionClientEntities clientPlayers = new SeclusionClientEntities();
    private String clientDimension;

    public record SuppressedAdd(SeclusionSnapshot.EntityKey key, UUID entityUuid) { }

    public Level0SeclusionNetFilter(AtomicReference<SeclusionSnapshot> snapshots, UUID observer) {
        this.snapshots = snapshots;
        this.observer = observer;
    }

    /** Lossless handoff of dropped spawns; no task or live-world access is run from Netty. */
    public List<SuppressedAdd> drainSuppressedAdds() {
        List<SuppressedAdd> drained = new ArrayList<>();
        for (SuppressedAdd add : suppressedAdds) {
            if (suppressedAdds.remove(add)) drained.add(add);
        }
        return drained;
    }

    public List<UUID> drainRewrittenListings() {
        List<UUID> drained = new ArrayList<>();
        for (UUID subject; (subject = rewrittenListings.poll()) != null;) drained.add(subject);
        return drained;
    }

    /** Emitted Add/Remove history is stronger evidence than vanilla tracking membership alone. */
    public boolean clientKnowsPlayer(String dimension, int id, UUID uuid) {
        return observer.equals(uuid) || clientPlayers.knows(dimension, id, uuid);
    }

    private String dimension(SeclusionSnapshot view) {
        if (clientDimension != null) return clientDimension;
        var player = view.players().get(observer);
        // A handler reinjected after Login still needs to remember the level of emitted Adds,
        // rather than re-infer it from a newer destination snapshot at the next Respawn.
        if (player != null) clientDimension = player.dimension();
        return clientDimension == null ? "" : clientDimension;
    }

    private void suppressed(SeclusionSnapshot view, int id, UUID uuid) {
        var player = view.players().get(observer);
        if (player != null) suppressedAdds.add(new SuppressedAdd(
                new SeclusionSnapshot.EntityKey(player.dimension(), id), uuid));
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (!(msg instanceof Packet<?> packet)) {
            super.write(ctx, msg, promise);
            return;
        }
        Packet<?> filtered;
        try {
            // One snapshot for the entire bundle: an update cannot split its policy halfway through.
            filtered = filter(packet, snapshots.get(), 0);
        } catch (RuntimeException failure) {
            ReferenceCountUtil.release(msg);
            promise.tryFailure(failure);
            ctx.fireExceptionCaught(failure); // Fail visibly; never silently bypass a failed privacy codec.
            return;
        }
        if (filtered == null) {
            ReferenceCountUtil.release(msg);
            promise.trySuccess(); // An intentional suppression still completes Connection's write contract.
            return;
        }
        if (filtered != msg) ReferenceCountUtil.release(msg);
        SeclusionBundleWriter.write(ctx, filtered, promise);
    }

    private Packet<?> filter(Packet<?> packet, SeclusionSnapshot view, int depth) {
        if (depth > 16) throw new IllegalArgumentException("Seclusion bundle nesting exceeds 16");
        if (packet instanceof ClientboundBundlePacket bundle) {
            List<Packet<?>> kept = new ArrayList<>();
            boolean changed = false;
            for (var child : bundle.subPackets()) {
                Packet<?> result = filter(child, view, depth + 1);
                if (result instanceof ClientboundBundlePacket nested) {
                    // The wire protocol has delimiters, not nested delimiters. Flatten synthesized bundles too.
                    nested.subPackets().forEach(kept::add);
                } else if (result != null) kept.add(result);
                changed |= result != child || result instanceof ClientboundBundlePacket;
            }
            if (kept.isEmpty()) return null;
            return changed ? SeclusionPackets.bundle(kept) : packet;
        }
        if (packet instanceof ClientboundLoginPacket login) {
            clientPlayers.clear();
            clientDimension = login.dimension().location().toString();
            return packet;
        }
        if (packet instanceof ClientboundRespawnPacket respawn) {
            String nextDimension = respawn.getDimension().location().toString();
            // Vanilla only replaces ClientLevel on a dimension change. Same-dimension respawn
            // replaces the local player, not the other players already present in that level.
            if (!nextDimension.equals(dimension(view))) clientPlayers.clear();
            clientDimension = nextDimension;
            return packet;
        }
        if (packet instanceof ClientboundRemoveEntitiesPacket remove) {
            for (int id : remove.getEntityIds()) clientPlayers.removed(dimension(view), id);
            return packet;
        }
        // Only real disconnect/logout removes PlayerInfo. Isolation never removes the chat identity.
        if (packet instanceof ClientboundPlayerInfoUpdatePacket info) {
            if (!info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED)) return packet;
            boolean changed = false;
            List<ClientboundPlayerInfoUpdatePacket.Entry> entries = new ArrayList<>(info.entries().size());
            for (var entry : info.entries()) {
                boolean hidden = entry.listed() && view.hiddenPlayer(observer, entry.profileId());
                entries.add(hidden ? SeclusionPackets.listed(entry, false) : entry);
                changed |= hidden;
            }
            if (!changed) return packet;
            Packet<?> rewritten = SeclusionPackets.playerInfo(info.actions(), entries);
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).listed() != info.entries().get(i).listed()) {
                    rewrittenListings.add(entries.get(i).profileId());
                }
            }
            return rewritten;
        }
        if (packet instanceof ClientboundSetPlayerTeamPacket team) return teams.filter(team, view, observer);
        if (packet instanceof ClientboundSetEntityLinkPacket link) {
            return view.hiddenEntity(observer, link.getSourceId()) || view.hiddenEntity(observer, link.getDestId())
                    ? null : packet;
        }
        if (packet instanceof ClientboundAddPlayerPacket add) {
            if (view.hiddenPlayer(observer, add.getPlayerId())) {
                suppressed(view, add.getEntityId(), add.getPlayerId());
                return null;
            }
            clientPlayers.added(dimension(view), add.getEntityId(), add.getPlayerId());
            return packet;
        }
        if (packet instanceof ClientboundAddEntityPacket add
                && add.getType() == net.minecraft.world.entity.EntityType.FISHING_BOBBER) {
            // FishingHook kills itself if its mandatory player owner is missing. Other vanilla
            // projectiles tolerate an unresolved owner: a distant shooter's Add may never be tracked.
            // Their visibility policy still applies below, but absence of that Add must not hide them.
            var self = view.players().get(observer);
            boolean ready = (self != null && self.entityId() == add.getData())
                    || clientPlayers.knows(dimension(view), add.getData());
            if (!ready) {
                suppressed(view, add.getId(), add.getUUID());
                return null;
            }
        }
        if (packet instanceof ClientboundSoundPacket sound) {
            return view.hiddenSound(observer, sound.getX(), sound.getY(), sound.getZ()) ? null : packet;
        }
        if (packet instanceof ClientboundLevelEventPacket event) {
            var p = event.getPos();
            return !event.isGlobalEvent() && (event.getType() == 2000 || event.getType() == 2001)
                    && view.hiddenSound(observer, p.getX() + .5, p.getY() + .5, p.getZ() + .5) ? null : packet;
        }
        if (packet instanceof ClientboundSetPassengersPacket passengers) {
            if (view.hiddenEntity(observer, passengers.getVehicle())) return null;
            int[] visible = Arrays.stream(passengers.getPassengers())
                    .filter(id -> !view.hiddenEntity(observer, id)).toArray();
            if (visible.length == passengers.getPassengers().length) return packet;
            return SeclusionPackets.withBuffer(buffer -> {
                buffer.writeVarInt(passengers.getVehicle());
                buffer.writeVarIntArray(visible);
                return new ClientboundSetPassengersPacket(buffer);
            });
        }
        int id = -1;
        if (packet instanceof ClientboundAddEntityPacket add) id = add.getId();
        else if (packet instanceof ClientboundMoveEntityPacket || packet instanceof ClientboundRotateHeadPacket
                || packet instanceof ClientboundEntityEventPacket || packet instanceof ClientboundRemoveMobEffectPacket) {
            // These 1.20.1 packets have no id getter. Read their public wire encoding, not named fields.
            // EntityEvent uses a fixed int rather than a VarInt.
            id = packet instanceof ClientboundEntityEventPacket ? SeclusionPackets.withBuffer(buffer -> {
                packet.write(buffer);
                return buffer.readInt();
            }) : SeclusionPackets.leadingEntityId(packet);
        } else if (packet instanceof ClientboundTeleportEntityPacket tp) id = tp.getId();
        else if (packet instanceof ClientboundSetEntityDataPacket data) id = data.id();
        else if (packet instanceof ClientboundSetEquipmentPacket equipment) id = equipment.getEntity();
        else if (packet instanceof ClientboundUpdateAttributesPacket attributes) id = attributes.getEntityId();
        else if (packet instanceof ClientboundSetEntityMotionPacket motion) id = motion.getId();
        else if (packet instanceof ClientboundAnimatePacket animation) id = animation.getId();
        else if (packet instanceof ClientboundSoundEntityPacket sound) id = sound.getId();
        else if (packet instanceof ClientboundUpdateMobEffectPacket effect) id = effect.getEntityId();
        else if (packet instanceof ClientboundHurtAnimationPacket hurt) id = hurt.id();
        else if (packet instanceof ClientboundDamageEventPacket damage) id = damage.entityId();
        else if (packet instanceof ClientboundBlockDestructionPacket destruction) id = destruction.getId();
        if (id >= 0 && view.hiddenEntity(observer, id)) {
            if (packet instanceof ClientboundAddEntityPacket add) suppressed(view, id, add.getUUID());
            return null;
        }
        return packet;
    }
}

package com.example.backrooms.world.level0.seclusion;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.RemoteChatSession;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Function;

/** 1.20.1 wire codecs for packets without public copy/id constructors. No reflection or Unsafe. */
public final class SeclusionPackets {
    private SeclusionPackets() { }

    public static int leadingEntityId(Packet<?> packet) {
        return withBuffer(buffer -> {
            packet.write(buffer);
            return buffer.readVarInt();
        });
    }

    public static ClientboundPlayerInfoUpdatePacket playerInfo(
            EnumSet<ClientboundPlayerInfoUpdatePacket.Action> actions,
            Collection<ClientboundPlayerInfoUpdatePacket.Entry> entries) {
        return withBuffer(buffer -> {
            buffer.writeEnumSet(actions, ClientboundPlayerInfoUpdatePacket.Action.class);
            buffer.writeVarInt(entries.size());
            for (var entry : entries) {
                buffer.writeUUID(entry.profileId());
                for (var action : actions) {
                    switch (action) {
                        case ADD_PLAYER -> {
                            buffer.writeUtf(entry.profile().getName(), 16);
                            buffer.writeGameProfileProperties(entry.profile().getProperties());
                        }
                        case INITIALIZE_CHAT -> buffer.writeNullable(entry.chatSession(), RemoteChatSession.Data::write);
                        case UPDATE_GAME_MODE -> buffer.writeVarInt(entry.gameMode().getId());
                        case UPDATE_LISTED -> buffer.writeBoolean(entry.listed());
                        case UPDATE_LATENCY -> buffer.writeVarInt(entry.latency());
                        case UPDATE_DISPLAY_NAME -> buffer.writeNullable(entry.displayName(), FriendlyByteBuf::writeComponent);
                    }
                }
            }
            return new ClientboundPlayerInfoUpdatePacket(buffer);
        });
    }

    public static ClientboundPlayerInfoUpdatePacket.Entry listed(
            ClientboundPlayerInfoUpdatePacket.Entry entry, boolean listed) {
        return new ClientboundPlayerInfoUpdatePacket.Entry(entry.profileId(), entry.profile(), listed,
                entry.latency(), entry.gameMode(), entry.displayName(), entry.chatSession());
    }

    public static ClientboundTeleportEntityPacket pairingBase(int id, Vec3 base, byte yaw, byte pitch, boolean grounded) {
        return withBuffer(buffer -> {
            buffer.writeVarInt(id);
            buffer.writeDouble(base.x);
            buffer.writeDouble(base.y);
            buffer.writeDouble(base.z);
            buffer.writeByte(yaw);
            buffer.writeByte(pitch);
            buffer.writeBoolean(grounded);
            return new ClientboundTeleportEntityPacket(buffer);
        });
    }

    public static int teamMethod(ClientboundSetPlayerTeamPacket packet) {
        if (packet.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.ADD) return 0;
        if (packet.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) return 1;
        if (packet.getParameters().isPresent()) return 2;
        return packet.getPlayerAction() == ClientboundSetPlayerTeamPacket.Action.ADD ? 3 : 4;
    }

    public static ClientboundSetPlayerTeamPacket team(ClientboundSetPlayerTeamPacket source,
                                                     int method, Collection<String> members) {
        return withBuffer(buffer -> {
            buffer.writeUtf(source.getName());
            buffer.writeByte(method);
            if (method == 0 || method == 2) source.getParameters().orElseThrow().write(buffer);
            if (method == 0 || method == 3 || method == 4) {
                buffer.writeCollection(members, FriendlyByteBuf::writeUtf);
            }
            return new ClientboundSetPlayerTeamPacket(buffer);
        });
    }

    public static ClientboundBundlePacket bundle(List<? extends Packet<?>> packets) {
        // All callers operate on clientbound game packets, including locally synthesized cleanup packets.
        return new ClientboundBundlePacket(packets.stream().map(SeclusionPackets::gamePacket).toList());
    }

    @SuppressWarnings("unchecked")
    private static Packet<ClientGamePacketListener> gamePacket(Packet<?> packet) {
        return (Packet<ClientGamePacketListener>) packet;
    }

    public static <T> T withBuffer(Function<FriendlyByteBuf, T> operation) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            return operation.apply(buffer);
        } finally {
            buffer.release();
        }
    }
}

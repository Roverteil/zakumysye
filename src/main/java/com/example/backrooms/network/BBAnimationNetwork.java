package com.example.backrooms.network;

import com.example.backrooms.Backrooms;
import com.example.backrooms.client.bbmodel.BBAnimationTargets;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Objects;
import java.util.UUID;

public final class BBAnimationNetwork {
    private static final String VERSION = "1";
    private static final int MAX_NAME = 128;
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Backrooms.MOD_ID, "bb_animation"),
            () -> VERSION, VERSION::equals, VERSION::equals);

    private BBAnimationNetwork() {}

    public static void register() {
        CHANNEL.messageBuilder(Packet.class, 0, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Packet::encode)
                .decoder(Packet::decode)
                .consumerMainThread((packet, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> BBAnimationTargets.receive(packet)))
                .add();
    }

    public static void triggerAnim(BlockEntity target, String controller, String clip, int transitionTicks) {
        if (!(target.getLevel() instanceof ServerLevel level) || target.isRemoved()) return;
        BlockPos pos = target.getBlockPos();
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk != null) {
            CHANNEL.send(PacketDistributor.TRACKING_CHUNK.with(() -> chunk),
                    new Packet(level.dimension().location(), pos, 0, null,
                            new Trigger(controller, clip, level.getGameTime(), transitionTicks)));
        }
    }

    public static void triggerAnim(Entity target, String controller, String clip, int transitionTicks) {
        if (!(target.level() instanceof ServerLevel level) || target.isRemoved()) return;
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> target),
                new Packet(level.dimension().location(), null, target.getId(), target.getUUID(),
                        new Trigger(controller, clip, level.getGameTime(), transitionTicks)));
    }

    public record Trigger(String controller, String clip, long startTick, int transitionTicks) {
        public Trigger {
            checkName(controller);
            checkName(clip);
            if (transitionTicks < 0 || transitionTicks > 1200) {
                throw new IllegalArgumentException("Invalid animation transition duration");
            }
        }
    }

    public record Packet(ResourceLocation dimension, BlockPos blockPos, int entityId, UUID entityUuid,
                         Trigger trigger) {
        private void encode(FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(dimension);
            buffer.writeBoolean(blockPos != null);
            if (blockPos != null) {
                buffer.writeBlockPos(blockPos);
            } else {
                buffer.writeVarInt(entityId);
                buffer.writeUUID(entityUuid);
            }
            buffer.writeUtf(trigger.controller, MAX_NAME);
            buffer.writeUtf(trigger.clip, MAX_NAME);
            buffer.writeLong(trigger.startTick);
            buffer.writeVarInt(trigger.transitionTicks);
        }

        private static Packet decode(FriendlyByteBuf buffer) {
            ResourceLocation dimension = buffer.readResourceLocation();
            boolean block = buffer.readBoolean();
            BlockPos pos = block ? buffer.readBlockPos() : null;
            int entityId = block ? 0 : buffer.readVarInt();
            UUID uuid = block ? null : buffer.readUUID();
            return new Packet(dimension, pos, entityId, uuid, new Trigger(buffer.readUtf(MAX_NAME),
                    buffer.readUtf(MAX_NAME), buffer.readLong(), buffer.readVarInt()));
        }
    }

    private static void checkName(String name) {
        if (Objects.requireNonNull(name).isBlank() || name.length() > MAX_NAME) {
            throw new IllegalArgumentException("Invalid animation name");
        }
    }
}

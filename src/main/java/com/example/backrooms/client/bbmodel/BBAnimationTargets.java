package com.example.backrooms.client.bbmodel;

import com.example.backrooms.network.BBAnimationNetwork.Packet;
import com.example.backrooms.network.BBAnimationNetwork.Trigger;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

public final class BBAnimationTargets {
    private static final Map<BlockEntityType<?>, BiConsumer<BlockEntity, Trigger>> BLOCKS = new HashMap<>();
    private static final Map<EntityType<?>, BiConsumer<Entity, Trigger>> ENTITIES = new HashMap<>();

    private BBAnimationTargets() {}

    public static <T extends BlockEntity> void registerBlock(BlockEntityType<T> type, Class<T> target,
                                                             BiConsumer<T, Trigger> handler) {
        BLOCKS.put(type, (block, trigger) -> handler.accept(target.cast(block), trigger));
    }

    public static <T extends Entity> void registerEntity(EntityType<T> type, Class<T> target,
                                                         BiConsumer<T, Trigger> handler) {
        ENTITIES.put(type, (entity, trigger) -> handler.accept(target.cast(entity), trigger));
    }

    public static void receive(Packet packet) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(packet.dimension())) return;
        if (packet.blockPos() != null) {
            if (!level.hasChunk(packet.blockPos().getX() >> 4, packet.blockPos().getZ() >> 4)) return;
            var block = level.getBlockEntity(packet.blockPos());
            if (block != null && !block.isRemoved()) {
                var handler = BLOCKS.get(block.getType());
                if (handler != null) handler.accept(block, packet.trigger());
            }
        } else {
            var entity = level.getEntity(packet.entityId());
            if (entity != null && !entity.isRemoved() && entity.getUUID().equals(packet.entityUuid())) {
                var handler = ENTITIES.get(entity.getType());
                if (handler != null) handler.accept(entity, packet.trigger());
            }
        }
    }
}

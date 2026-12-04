package com.example.backrooms.world.level0.seclusion;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;
import java.util.Set;

/**
 * Read-only server-thread bridge to the vanilla tracker. SRG names are resolved by Forge in dev/prod.
 * There is no public API for seenBy or the relative movement base in 1.20.1. Callers must surface
 * failure and refuse a synthetic spawn, never guess membership or mutate vanilla's shared tracker.
 */
public final class SeclusionTrackingAccess {
    private static Field entityMap;
    private static Field seenBy;
    private static Field serverEntity;
    private static Field positionCodec;
    private static Field base;

    private SeclusionTrackingAccess() { }

    /** null means the observer is not currently in vanilla's seenBy set. */
    public static Vec3 pairingBase(ServerPlayer observer, Entity subject) {
        if (!observer.serverLevel().getServer().isSameThread()) {
            throw new IllegalStateException("Vanilla tracking read outside server thread");
        }
        try {
            if (entityMap == null) entityMap = ObfuscationReflectionHelper.findField(ChunkMap.class, "f_140150_");
            Int2ObjectMap<?> map = (Int2ObjectMap<?>) entityMap.get(observer.serverLevel().getChunkSource().chunkMap);
            Object tracked = map.get(subject.getId());
            if (tracked == null) return null;
            if (seenBy == null) seenBy = ObfuscationReflectionHelper.findField(tracked.getClass(), "f_140475_");
            if (!((Set<?>) seenBy.get(tracked)).contains(observer.connection)) return null;
            if (serverEntity == null) serverEntity = ObfuscationReflectionHelper.findField(tracked.getClass(), "f_140471_");
            if (positionCodec == null) positionCodec = ObfuscationReflectionHelper.findField(ServerEntity.class, "f_214995_");
            if (base == null) base = ObfuscationReflectionHelper.findField(VecDeltaCodec.class, "f_238015_");
            Object codec = positionCodec.get(serverEntity.get(tracked));
            return (Vec3) base.get(codec);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            throw new IllegalStateException("Cannot read Forge 1.20.1 vanilla pairing base (SRG tracking fields)", failure);
        }
    }
}

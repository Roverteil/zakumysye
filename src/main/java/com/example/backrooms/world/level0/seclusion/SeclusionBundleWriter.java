package com.example.backrooms.world.level0.seclusion;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.PromiseCombiner;
import net.minecraft.network.protocol.BundlerInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;

import java.util.ArrayList;
import java.util.List;

/** Expansion may exceed the vanilla 4096-packet limit even when the input bundle was legal. */
public final class SeclusionBundleWriter {
    private SeclusionBundleWriter() { }

    public static List<Packet<?>> bounded(Packet<?> packet) {
        if (!(packet instanceof ClientboundBundlePacket bundle)) return List.of(packet);
        List<Packet<?>> flat = new ArrayList<>();
        bundle.subPackets().forEach(flat::add);
        if (flat.size() <= BundlerInfo.BUNDLE_SIZE_LIMIT) return List.of(packet);
        List<Packet<?>> parts = new ArrayList<>();
        for (int from = 0; from < flat.size(); from += BundlerInfo.BUNDLE_SIZE_LIMIT) {
            parts.add(SeclusionPackets.bundle(flat.subList(from,
                    Math.min(flat.size(), from + BundlerInfo.BUNDLE_SIZE_LIMIT))));
        }
        return List.copyOf(parts);
    }

    public static void write(ChannelHandlerContext ctx, Packet<?> packet, ChannelPromise original) {
        List<Packet<?>> parts = bounded(packet);
        if (parts.size() == 1) {
            ctx.write(packet, original);
            return;
        }
        // The parent completes once, after ALL writes, and preserves failure of ANY fragment.
        PromiseCombiner completion = new PromiseCombiner(ctx.executor());
        for (Packet<?> part : parts) {
            ChannelPromise promise = ctx.newPromise();
            completion.add((Future<?>) promise);
            try {
                ctx.write(part, promise);
            } catch (RuntimeException failure) {
                ReferenceCountUtil.release(part);
                promise.tryFailure(failure);
            }
        }
        completion.finish(original.unvoid());
    }
}

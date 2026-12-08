package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

final class Level0RegenSafety {
    static final int ESCAPE_RADIUS = 32;
    private static final int ESCAPE_HEIGHT = 4;
    private static final int RAY_LIMIT = 12_288;
    private static final double EPS = 1.0e-5;
    private static final int[][] NEIGHBORS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final double[][] FACE_OFFSETS = {
            {0, 0, 0}, {.49, 0, 0}, {-.49, 0, 0}, {0, .49, 0}, {0, -.49, 0}, {0, 0, .49}, {0, 0, -.49}
    };

    record Placement(BlockPos pos, BlockState state) {}

    private final List<? extends Player> players;
    private final int viewRange;
    private final boolean protectSight;
    private final LoadedView before;
    final Map<BlockPos, BlockState> states = new HashMap<>();
    private int rays;

    Level0RegenSafety(ServerLevel level, boolean protectSight) {
        this.players = level.players().stream().filter(p -> !p.isSpectator()).toList();
        this.viewRange = 16 * (level.getServer().getPlayerList().getViewDistance() + 1);
        this.protectSight = protectSight;
        this.before = new LoadedView(level, Map.of(), new HashMap<>());
    }

    boolean canMatter(Rect rect) {
        int range = protectSight ? Math.max(viewRange, ESCAPE_RADIUS + 2) : ESCAPE_RADIUS + 2;
        return players.stream().anyMatch(p -> near(p, rect, range));
    }

    boolean nearBody(BlockPos pos) {
        return players.stream().anyMatch(p -> p.getBoundingBox().inflate(0, 1, 0)
                .intersects(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1));
    }

    BlockState afterAt(BlockPos pos) {
        BlockState staged = states.get(pos);
        return staged == null ? before.getBlockState(pos) : staged;
    }

    boolean known(BlockPos pos) {
        return before.chunk(pos) != null;
    }

    boolean visibleRoomSample(Player player, Vec3 eye, Vec3 end) {
        var hit = before.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS || !known(hit.getBlockPos());
    }

    boolean allows(List<Placement> transientWrites) {
        var after = new LoadedView(before.level, states, before.chunks);
        for (Player player : players) {
            AABB body = player.getBoundingBox();
            CollisionContext collision = CollisionContext.of(player);
            for (Placement write : transientWrites) {
                if (hits(after, collision, body, write.pos, write.state)) return false;
            }
            BlockPos start = BlockPos.containing(player.getX(), body.minY + EPS, player.getZ());
            boolean affectsEscape = false;
            for (var entry : states.entrySet()) {
                var pos = entry.getKey();
                var prior = before.getBlockState(pos);
                var next = entry.getValue();
                if (prior.equals(next)) continue;
                if (hits(after, collision, body, pos, next) && !hits(before, collision, body, pos, prior)) {
                    return false;
                }
                if (close(start, pos, ESCAPE_RADIUS + 1, ESCAPE_HEIGHT + 2)
                        && !prior.getCollisionShape(before, pos, collision).toAabbs()
                                .equals(next.getCollisionShape(after, pos, collision).toAabbs())) {
                    affectsEscape = true;
                }
            }
            if (affectsEscape) {
                AABB foot = new AABB(body.minX, body.minY - .02, body.minZ, body.maxX, body.minY, body.maxZ);
                if (player.onGround() && collides(before, collision, foot) && !collides(after, collision, foot)) {
                    return false;
                }
                double width = (body.maxX - body.minX) * .5;
                double depth = (body.maxZ - body.minZ) * .5;
                double height = body.maxY - body.minY;
                if (losesEscape(start, ESCAPE_RADIUS, ESCAPE_HEIGHT,
                        walking(before, collision, width, depth, height),
                        walking(after, collision, width, depth, height))) return false;
            }
        }
        if (!protectSight || states.isEmpty()) return true;
        var opacity = new HashMap<BlockPos, Integer>();
        ToIntFunction<BlockPos> occluders = pos -> {
            Integer cached = opacity.get(pos);
            if (cached != null) return cached;
            int flags = -1;
            if (before.chunk(pos) != null) {
                flags = before.getBlockState(pos).isSolidRender(before, pos) ? 1 : 0;
                if (after.getBlockState(pos).isSolidRender(after, pos)) flags |= 2;
            }
            opacity.put(pos.immutable(), flags);
            return flags;
        };
        for (Player player : players) {
            Vec3 eye = player.getEyePosition();
            for (var entry : states.entrySet()) {
                BlockPos pos = entry.getKey();
                if (Math.abs(eye.x - pos.getX() - .5) > viewRange
                        || Math.abs(eye.z - pos.getZ() - .5) > viewRange) continue;
                if (before.getBlockState(pos).equals(entry.getValue())) continue;
                if (visible(eye, pos, occluders)) return false;
            }
        }
        return true;
    }

    private boolean visible(Vec3 eye, BlockPos pos, ToIntFunction<BlockPos> occluders) {
        for (double[] face : FACE_OFFSETS) {
            if (++rays > RAY_LIMIT) return true;
            Vec3 end = new Vec3(pos.getX() + .5 + face[0], pos.getY() + .5 + face[1], pos.getZ() + .5 + face[2]);
            if (clearSightEither(eye, end, pos, occluders)) return true;
        }
        return false;
    }

    static boolean clearSight(BlockGetter view, Vec3 eye, Vec3 end, BlockPos target, Predicate<BlockPos> known) {
        return clearSightEither(eye, end, target, pos -> !known.test(pos) ? -1
                : view.getBlockState(pos).isSolidRender(view, pos) ? 3 : 0);
    }

    static boolean clearSightEither(Vec3 eye, Vec3 end, BlockPos target, ToIntFunction<BlockPos> occluders) {
        int[] blocked = {0};
        return BlockGetter.traverseBlocks(eye, end, blocked, (flags, pos) -> {
            if (pos.equals(target)) return true;
            int mask = occluders.applyAsInt(pos);
            if (mask < 0) return true;
            flags[0] |= mask;
            return flags[0] == 3 ? Boolean.FALSE : null;
        }, flags -> true);
    }

    private static boolean near(Player player, Rect rect, int range) {
        return player.getX() >= rect.x0() - range && player.getX() < rect.x1() + range
                && player.getZ() >= rect.z0() - range && player.getZ() < rect.z1() + range;
    }

    private static boolean close(BlockPos a, BlockPos b, int horizontal, int vertical) {
        return Math.abs(a.getX() - b.getX()) <= horizontal && Math.abs(a.getZ() - b.getZ()) <= horizontal
                && Math.abs(a.getY() - b.getY()) <= vertical;
    }

    static boolean hits(BlockGetter view, CollisionContext ctx, AABB body, BlockPos pos, BlockState state) {
        if (!body.inflate(0, 1, 0).intersects(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1)) return false;
        return state.getCollisionShape(view, pos, ctx).toAabbs().stream()
                .anyMatch(box -> body.intersects(box.move(pos.getX(), pos.getY(), pos.getZ())));
    }

    private static boolean collides(BlockGetter view, CollisionContext ctx, AABB body) {
        var pos = new BlockPos.MutableBlockPos();
        for (int x = (int) Math.floor(body.minX + EPS); x <= (int) Math.floor(body.maxX - EPS); x++) {
            for (int z = (int) Math.floor(body.minZ + EPS); z <= (int) Math.floor(body.maxZ - EPS); z++) {
                for (int y = (int) Math.floor(body.minY + EPS) - 1; y <= (int) Math.floor(body.maxY - EPS); y++) {
                    pos.set(x, y, z);
                    if (hits(view, ctx, body, pos, view.getBlockState(pos))) return true;
                }
            }
        }
        return false;
    }

    interface Walk {
        boolean free(BlockPos feet);
        boolean supported(BlockPos feet);
    }

    private static Walk walking(BlockGetter view, CollisionContext ctx, double w, double d, double h) {
        return new Walk() {
            private AABB frame(BlockPos at, double bottom, double top) {
                return new AABB(at.getX() + .5 - w, at.getY() + bottom, at.getZ() + .5 - d,
                        at.getX() + .5 + w, at.getY() + top, at.getZ() + .5 + d);
            }

            @Override
            public boolean free(BlockPos at) {
                return !collides(view, ctx, frame(at, 0, h));
            }

            @Override
            public boolean supported(BlockPos at) {
                return collides(view, ctx, frame(at, -.02, 0));
            }
        };
    }

    static boolean losesEscape(BlockPos start, int radius, int maxHeight, Walk before, Walk after) {
        int reach = walkingReach(start, radius, maxHeight, before);
        if (reach == 0) return false;
        // A pocket can lose its way out even if its old route never reached the full horizon.
        int needed = reach == radius ? radius : Math.min(reach, 3);
        return walkingReach(start, needed, maxHeight, after) < needed;
    }

    private static int walkingReach(BlockPos start, int radius, int maxHeight, Walk walk) {
        if (!walk.free(start)) return 0;
        int width = 2 * radius + 1, height = 2 * maxHeight + 1;
        boolean[] queued = new boolean[width * width * height];
        var queue = new ArrayDeque<BlockPos>();
        queue.add(start);
        queued[(radius * width + radius) * height + maxHeight] = true;
        int reach = 0;
        while (!queue.isEmpty()) {
            var here = queue.removeFirst();
            reach = Math.max(reach, Math.max(Math.abs(here.getX() - start.getX()), Math.abs(here.getZ() - start.getZ())));
            if (reach == radius) return radius;
            for (int[] direction : NEIGHBORS) {
                for (int dy = 0; dy <= 2; dy++) {
                    int step = dy == 2 ? -1 : dy;
                    var next = here.offset(direction[0], step, direction[1]);
                    int y = next.getY() - start.getY();
                    if (Math.abs(y) > maxHeight) continue;
                    int x = next.getX() - start.getX() + radius, z = next.getZ() - start.getZ() + radius;
                    int index = (x * width + z) * height + y + maxHeight;
                    if (queued[index] || !walk.free(next) || !walk.supported(next)) continue;
                    if ((step > 0 && !walk.free(here.above())) || (step < 0 && !walk.free(next.above()))) continue;
                    queued[index] = true;
                    queue.addLast(next);
                }
            }
        }
        return reach;
    }

    private static final class LoadedView implements BlockGetter {
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> staged;
        private final Map<Long, Optional<LevelChunk>> chunks;

        private LoadedView(ServerLevel level, Map<BlockPos, BlockState> staged,
                           Map<Long, Optional<LevelChunk>> chunks) {
            this.level = level;
            this.staged = staged;
            this.chunks = chunks;
        }

        private LevelChunk chunk(BlockPos pos) {
            int x = pos.getX() >> 4, z = pos.getZ() >> 4;
            return chunks.computeIfAbsent(ChunkPos.asLong(x, z), key ->
                    level.getChunk(x, z, ChunkStatus.FULL, false) instanceof LevelChunk loaded
                            ? Optional.of(loaded) : Optional.empty()).orElse(null);
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            BlockState state = staged.get(pos);
            if (state != null) return state;
            LevelChunk chunk = chunk(pos);
            return chunk == null ? Blocks.BEDROCK.defaultBlockState() : chunk.getBlockState(pos);
        }

        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
}

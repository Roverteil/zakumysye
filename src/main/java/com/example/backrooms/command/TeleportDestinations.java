package com.example.backrooms.command;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

final class TeleportDestinations {
    private TeleportDestinations() {
    }

    static boolean isWithinBounds(ServerLevel level, Vec3 destination) {
        if (!Double.isFinite(destination.x) || !Double.isFinite(destination.y) || !Double.isFinite(destination.z)) {
            return false;
        }
        AABB body = EntityType.PLAYER.getDimensions().makeBoundingBox(destination);
        var border = level.getWorldBorder();
        return body.minY >= level.getMinBuildHeight() && body.maxY <= level.getMaxBuildHeight()
                && body.minX >= -Level.MAX_LEVEL_SIZE && body.maxX < Level.MAX_LEVEL_SIZE
                && body.minZ >= -Level.MAX_LEVEL_SIZE && body.maxZ < Level.MAX_LEVEL_SIZE
                && body.minX >= border.getMinX() && body.maxX <= border.getMaxX()
                && body.minZ >= border.getMinZ() && body.maxZ <= border.getMaxZ();
    }

    private static boolean isSafeArrival(ServerLevel level, Vec3 destination) {
        if (!isWithinBounds(level, destination)) {
            return false;
        }
        AABB body = EntityType.PLAYER.getDimensions().makeBoundingBox(destination);
        // Read the blocks before the collision query, which may not load missing chunks.
        return level.getBlockStates(body.deflate(1.0E-7)).noneMatch(state ->
                        !state.getFluidState().isEmpty() || EntityType.PLAYER.isBlockDangerous(state))
                && level.noCollision(body);
    }

    static Optional<Vec3> respawn(ServerLevel level, BlockPos pos, float angle, boolean forced) {
        if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
            return Optional.empty();
        }
        // The final flag is keepEverything: vanilla checks the bed or respawn anchor without consuming a charge.
        return Player.findRespawnPositionAndUseSpawnBlock(level, pos, angle, forced, true)
                .filter(destination -> isSafeArrival(level, destination));
    }

    static Optional<Vec3> findSafeSpot(ServerLevel level, int cx, int cz, int radius, int minY, int maxY) {
        // A separate RNG leaves the world's random sequence unchanged.
        RandomSource rng = RandomSource.create();
        for (int i = 0; i < 64; i++) {
            int x = cx + rng.nextInt(radius * 2 + 1) - radius;
            int z = cz + rng.nextInt(radius * 2 + 1) - radius;
            for (int y = minY; y <= maxY; y++) {
                BlockPos pos = new BlockPos(x, y, z);
                Vec3 destination = Vec3.atBottomCenterOf(pos);
                if (!isWithinBounds(level, destination)) {
                    continue;
                }
                var floor = level.getBlockState(pos.below());
                if (level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir()
                        && floor.isFaceSturdy(level, pos.below(), Direction.UP)
                        && !EntityType.PLAYER.isBlockDangerous(floor) && isSafeArrival(level, destination)) {
                    return Optional.of(destination);
                }
            }
        }
        return Optional.empty();
    }

    static Optional<Vec3> sharedSpawn(ServerLevel level) {
        BlockPos spawn = level.getSharedSpawnPos();
        Optional<Vec3> exact = safeStandUp(level, spawn);
        if (exact.isPresent()) {
            return exact;
        }
        // Search the surface in a small area around spawn without falling back to an unchecked position.
        for (int radius = 0; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    int x = spawn.getX() + dx;
                    int z = spawn.getZ() + dz;
                    if (!level.isInWorldBounds(new BlockPos(x, level.getMinBuildHeight(), z))
                            || !level.getWorldBorder().isWithinBounds(x + 0.5, z + 0.5)) {
                        continue;
                    }
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    Optional<Vec3> destination = safeStandUp(level, new BlockPos(x, y, z));
                    if (destination.isPresent()) {
                        return destination;
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Vec3> safeStandUp(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos) || !level.isInWorldBounds(pos.below())
                || !level.getWorldBorder().isWithinBounds(pos)) {
            return Optional.empty();
        }
        Vec3 destination = DismountHelper.findSafeDismountLocation(EntityType.PLAYER, level, pos, true);
        return Optional.ofNullable(destination).filter(value -> isSafeArrival(level, value));
    }
}

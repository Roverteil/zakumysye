package com.example.backrooms.command;

import com.example.backrooms.world.ModDimensions;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.level0.Level0Constants;
import com.example.backrooms.world.gen.level0.Level0PrefabPlace;
import com.example.backrooms.world.gen.level0.Level0Prefabs;
import com.example.backrooms.world.gen.level0.Level0Seeds;
import com.example.backrooms.world.level0.Level0Log;
import com.example.backrooms.world.level0.Level0SaveData;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

public class BackroomsCommands {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("backrooms")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("teleport")
                        .then(Commands.argument("level", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ModDimensions.ALIASES.keySet(), builder))
                                .executes(ctx -> teleportToLevel(ctx, false))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> teleportToLevel(ctx, true)))))
                .then(Commands.literal("escape")
                        .executes(ctx -> escape(ctx, false))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> escape(ctx, true))))
                .then(Commands.literal("locate")
                        .then(Commands.argument("target", StringArgumentType.word())
                                .suggests(BackroomsCommands::suggestLocateTargets)
                                .executes(ctx -> locatePrefab(ctx, 32, false))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 128))
                                        .executes(ctx -> locatePrefab(ctx,
                                                IntegerArgumentType.getInteger(ctx, "radius"), false))
                                        .then(Commands.literal("tp")
                                                .executes(ctx -> locatePrefab(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "radius"), true))))
                                .then(Commands.literal("tp")
                                        .executes(ctx -> locatePrefab(ctx, 32, true)))))
                .then(Commands.literal("debug")
                        .then(Commands.literal("room")
                                .executes(BackroomsCommands::debugRoom))
                        .then(Commands.literal("frozen")
                                .executes(BackroomsCommands::debugFrozen))
                        .then(Commands.literal("regen")
                                .executes(BackroomsCommands::debugRegen))
                        .then(Commands.literal("bump")
                                .executes(BackroomsCommands::debugBump))
                        .then(Commands.literal("geom")
                                .executes(BackroomsCommands::debugGeom))
                        .then(Commands.literal("light")
                                .executes(BackroomsCommands::debugLight))
                        .then(Commands.literal("shaft")
                                .executes(BackroomsCommands::debugShaft))
                        .then(Commands.literal("relight")
                                .executes(ctx -> debugRelight(ctx, 1))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(0, 4))
                                        .executes(ctx -> debugRelight(ctx,
                                                IntegerArgumentType.getInteger(ctx, "radius")))))
                        .then(Commands.literal("relamp")
                                .executes(ctx -> debugRelamp(ctx, 0))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(0, 2))
                                        .executes(ctx -> debugRelamp(ctx,
                                                IntegerArgumentType.getInteger(ctx, "radius")))))
                        .then(Commands.literal("hum")
                                .executes(ctx -> debugHum(ctx, 1))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(0, 2))
                                        .executes(ctx -> debugHum(ctx,
                                                IntegerArgumentType.getInteger(ctx, "radius")))))
                        .then(Commands.literal("lamps")
                                .executes(BackroomsCommands::debugLamps))
                        .then(Commands.literal("seclusion")
                                .executes(BackroomsCommands::debugSeclusion))));
    }

    private static int teleportToLevel(CommandContext<CommandSourceStack> ctx, boolean withPos) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        MinecraftServer server = source.getServer();
        ServerPlayer player = source.getPlayerOrException();

        String alias = StringArgumentType.getString(ctx, "level");
        ResourceKey<Level> dimKey = ModDimensions.ALIASES.get(alias);
        if (dimKey == null) {
            source.sendFailure(Component.translatable("commands.backrooms.teleport.unknown_level",
                    alias, String.join(", ", ModDimensions.ALIASES.keySet())));
            return 0;
        }
        ServerLevel target = server.getLevel(dimKey);
        if (target == null) {
            source.sendFailure(Component.translatable("commands.backrooms.teleport.dimension_not_loaded",
                    dimKey.location().toString()));
            return 0;
        }

        Vec3 dest;
        if (withPos) {
            dest = Vec3.atBottomCenterOf(BlockPosArgument.getBlockPos(ctx, "pos"));
            if (!checkDestinationBounds(source, target, dest)) {
                return 0;
            }
        } else {
            Optional<Vec3> safe = TeleportDestinations.findSafeSpot(target, 0, 0, 40,
                    Level0Constants.WALL_MIN_Y, Level0Constants.WALL_MAX_Y - 1);
            if (safe.isEmpty()) {
                source.sendFailure(Component.translatable("commands.backrooms.teleport.no_safe_destination", alias));
                return 0;
            }
            dest = safe.get();
        }
        player.teleportTo(target, dest.x, dest.y, dest.z,
                player.getYRot(), player.getXRot());
        BlockPos block = BlockPos.containing(dest);
        source.sendSuccess(() -> Component.translatable("commands.backrooms.teleport.success",
                alias, block.getX(), block.getY(), block.getZ()), true);
        return 1;
    }

    private static int escape(CommandContext<CommandSourceStack> ctx, boolean withPos) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        MinecraftServer server = source.getServer();
        ServerPlayer player = source.getPlayerOrException();

        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            source.sendFailure(Component.translatable("commands.backrooms.escape.overworld_not_loaded"));
            return 0;
        }
        ServerLevel target;
        Vec3 dest;
        if (withPos) {
            target = overworld;
            dest = Vec3.atBottomCenterOf(BlockPosArgument.getBlockPos(ctx, "pos"));
            if (!checkDestinationBounds(source, target, dest)) {
                return 0;
            }
        } else {
            BlockPos respawn = player.getRespawnPosition();
            ServerLevel respawnLevel = server.getLevel(player.getRespawnDimension());
            Optional<Vec3> safeRespawn = respawn != null && respawnLevel != null
                    ? TeleportDestinations.respawn(respawnLevel, respawn, player.getRespawnAngle(), player.isRespawnForced())
                    : Optional.empty();
            if (safeRespawn.isPresent()) {
                target = respawnLevel;
                dest = safeRespawn.get();
            } else {
                target = overworld;
                Optional<Vec3> safeSpawn = TeleportDestinations.sharedSpawn(overworld);
                if (safeSpawn.isEmpty()) {
                    source.sendFailure(Component.translatable("commands.backrooms.escape.no_safe_spawn"));
                    return 0;
                }
                dest = safeSpawn.get();
            }
        }
        player.teleportTo(target, dest.x, dest.y, dest.z,
                player.getYRot(), player.getXRot());
        source.sendSuccess(() -> Component.translatable("commands.backrooms.escape.success"), true);
        return 1;
    }

    private static boolean checkDestinationBounds(CommandSourceStack source, ServerLevel target, Vec3 destination) {
        if (!TeleportDestinations.isWithinBounds(target, destination)) {
            source.sendFailure(Component.translatable("commands.backrooms.destination_out_of_bounds"));
            return false;
        }
        return true;
    }

    private static Component notBackroomsDimension(ServerLevel level) {
        return Component.translatable("commands.backrooms.not_backrooms_dimension",
                level.dimension().location().toString());
    }

    /**
     * Read-only cell and room diagnostics. {@code Level0Layout.cellOf} reports the
     * 32x32 cell containing the player, not the corridor's owner: a corridor can
     * extend beyond the cell that carved it.
     * Room IDs ({@code c_x_z}) are stored per dimension. The stable 3x3 spawn plaza
     * does not regenerate or use prefabs. Phase 0 is the original interior; a bump
     * changes the interior but not door slots. The next eligible tick is when the
     * room can next bump. Style identifies the dimension's palette.
     * In the door data, {@code parent} is the connectivity tree step toward (0,0)
     * on the dominant axis ({@code -} at the origin). E/S/W/N slots are center
     * offsets along the cell edge: 2 through 30, {@code x} for a closed edge,
     * or {@code a+b} for two slots to one neighbor at least five blocks apart.
     * Slots depend only on the seed and the edge endpoints.
     * {@code prefab=[...]} is the NBT claim at the current phase: {@code -} for a
     * procedural or spawn room, or {@code id WxD rot=N ... rarity}; {@code dN}
     * is depth and {@code lN} is lift. {@code =in} means an internal footprint
     * edge with no doors (only relevant for footprints larger than 32 blocks).
     */
    private static int debugRoom(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        String style = ModDimensions.styleFor(level.dimension());
        if (style == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        BlockPos p = player.blockPosition();
        int ccx = Level0Layout.cellOf(p.getX());
        int ccz = Level0Layout.cellOf(p.getZ());
        String roomId = Level0Layout.roomId(ccx, ccz);
        boolean spawn = Level0Layout.isSpawnCell(ccx, ccz);
        Level0SaveData data = Level0SaveData.get(level);
        // Diagnostics must not create room entries in SavedData.
        Level0SaveData.RoomState prs = data.peekRoom(roomId);
        int phase = prs != null ? prs.phase : 0;
        String nextStr = prs != null ? Long.toString(prs.nextEligible) : "new";
        // Bind the level config: describeCell reads its settings through cfg().
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForStyle(style));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForStyle(style));
        String doors;
        try {
            doors = com.example.backrooms.world.gen.level0.Level0Debug.describeCell(
                    level.getSeed(), ccx, ccz, phase,
                    id -> {
                        Level0SaveData.RoomState s = data.peekRoom(id);
                        return s != null ? s.phase : 0;
                    });
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
        String msg = "cell=[" + ccx + "," + ccz + "] room=" + roomId
                + " spawn=" + spawn + " phase=" + phase + " nextEligible=" + nextStr
                + " style=" + style + " doors[" + doors + "]";
        Object nextEligible = prs != null ? prs.nextEligible
                : Component.translatable("commands.backrooms.debug.room.new");
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.room",
                ccx, ccz, roomId, spawn, phase, nextEligible, style, Component.literal(doors)), false);
        Level0Log.debug("debug room by {}: {}", player.getGameProfile().getName(), msg);
        return 1;
    }

    /** Read-only check of whether an anchor or spawn freezes the chunk. */
    private static int debugFrozen(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        String style = ModDimensions.styleFor(level.dimension());
        if (style == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(player.blockPosition());
        Level0SaveData data = Level0SaveData.get(level);
        boolean frozen = data.isChunkAnchored(cp.toLong());
        boolean hasAnchors = data.hasAnchors();
        String msg = "chunk=[" + cp.x + "," + cp.z + "] frozen=" + frozen + " hasAnchors=" + hasAnchors;
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.frozen",
                cp.x, cp.z, frozen, hasAnchors), false);
        Level0Log.debug("debug frozen by {}: {}", player.getGameProfile().getName(), msg);
        return 1;
    }

    /**
     * Read-only multiplayer seclusion diagnostics: effective setting, dimension,
     * anchors containing the player, team group, visible and hidden players,
     * and current team. Reads {@code anchorEntries} without growing the save.
     */
    private static int debugSeclusion(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        if (ModDimensions.styleFor(level.dimension()) == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        String msg = com.example.backrooms.world.level0.Level0SeclusionService.debugState(player);
        // Keep the raw snapshot comparable with the server log.
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.seclusion",
                Component.literal(msg)), false);
        Level0Log.debug("debug seclusion by {}: {}", player.getGameProfile().getName(), msg);
        return 1;
    }

    /** Read-only view of dimension regeneration settings and recent scheduler bumps. */
    private static int debugRegen(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        String style = ModDimensions.styleFor(level.dimension());
        if (style == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        com.example.backrooms.config.LevelConfig cfg =
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension());
        java.util.List<String> recent =
                com.example.backrooms.world.level0.Level0RegenScheduler.recentBumps();
        Component history = recent.isEmpty()
                ? Component.translatable("commands.backrooms.debug.regen.no_bumps")
                : Component.translatable("commands.backrooms.debug.regen.recent_bumps",
                        Component.literal(String.join(" | ", recent)));
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.regen",
                cfg.regenScheduler, cfg.regenLoadBump, cfg.regenIntervalTicks, cfg.regenMaxRoomsPerCycle,
                cfg.regenRadiusChunks, cfg.regenResetMargin, cfg.regenSkipSame, cfg.regenSplitMass,
                cfg.regenDirtyResync, level.getGameTime(), history), false);
        return 1;
    }

    /**
     * Force a bump in the player's cell using the scheduled path (phase change,
     * recarve, and {@code debug regen} history), without waiting for eligibility
     * or checking visibility. Spawn and anchor-frozen cells are still protected.
     */
    private static int debugBump(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        BlockPos p = player.blockPosition();
        int ccx = Level0Layout.cellOf(p.getX());
        int ccz = Level0Layout.cellOf(p.getZ());
        var msg = com.example.backrooms.world.level0.Level0RegenScheduler
                .forceBumpCell(level, ccx, ccz);
        source.sendSuccess(() -> msg, false);
        return 1;
    }

    /** Server light levels at the player's feet and nearby lamp counts. */
    private static int debugLight(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        BlockPos feet = player.blockPosition();
        int blockLight = level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, feet);
        int skyLight = level.getBrightness(net.minecraft.world.level.LightLayer.SKY, feet);
        int lamps = 0;
        int lit = 0;
        var buzzReg = com.example.backrooms.block.Blocks.BUZZING_LAMP.get();
        var steadyReg = com.example.backrooms.block.Blocks.STEADY_BUZZING_LAMP.get();
        var trapReg = com.example.backrooms.block.Blocks.TRAP_LAMP.get();
        for (int dx = -8; dx <= 8; dx++) {
            for (int dy = -3; dy <= 5; dy++) {
                for (int dz = -8; dz <= 8; dz++) {
                    net.minecraft.world.level.block.state.BlockState st =
                            level.getBlockState(feet.offset(dx, dy, dz));
                    if (st.is(buzzReg) || st.is(steadyReg) || st.is(trapReg)) {
                        lamps++;
                        if (st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT)) {
                            lit++;
                        }
                    }
                }
            }
        }
        String msg = "light block=" + blockLight + " sky=" + skyLight
                + " lamps8=" + lamps + " lit=" + lit + " at " + feet.toShortString();
        Component feedback = Component.translatable("commands.backrooms.debug.light",
                feet.toShortString(), blockLight, skyLight, lamps, lit);
        source.sendSuccess(() -> feedback, false);
        Level0Log.debug("debug light by {}: {}", player.getGameProfile().getName(), msg);
        return 1;
    }

    /**
     * Shaft and rim diagnostics for the column at the player's feet: server block
     * codes from y=37 down to 0, four under-floor neighbors, cell, phase, and prefab.
     * Codes: A air, F carpet, W wallpaper, D decor, H charred wallpaper, C ceiling,
     * K reality failure, L lamp, M marker, R anchor, ? other.
     */
    private static int debugShaft(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        if (ModDimensions.styleFor(level.dimension()) == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        BlockPos feet = player.blockPosition();
        int x = feet.getX();
        int z = feet.getZ();
        int f = Level0Constants.FLOOR_Y;
        int u = f - 1;
        StringBuilder col = new StringBuilder();
        for (int y = Level0Constants.CAP_Y; y >= 0; y--) {
            col.append(shaftCode(level.getBlockState(new BlockPos(x, y, z))));
        }
        String rim = "N=" + shaftCode(level.getBlockState(new BlockPos(x, u, z - 1)))
                + "S=" + shaftCode(level.getBlockState(new BlockPos(x, u, z + 1)))
                + "W=" + shaftCode(level.getBlockState(new BlockPos(x - 1, u, z)))
                + "E=" + shaftCode(level.getBlockState(new BlockPos(x + 1, u, z)));
        int ccx = Level0Layout.cellOf(x);
        int ccz = Level0Layout.cellOf(z);
        Level0SaveData data = Level0SaveData.get(level);
        Level0SaveData.RoomState shaftRs = data.peekRoom(Level0Layout.roomId(ccx, ccz));
        int phase = shaftRs != null ? shaftRs.phase : 0;
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        String prefab;
        try {
            prefab = Level0Prefabs.describePrefab(level.getSeed(), ccx, ccz, phase);
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
        String first = prefab.contains(" ") ? prefab.substring(0, prefab.indexOf(' ')) : prefab;
        char floor = shaftCode(level.getBlockState(new BlockPos(x, f, z)));
        String msg1 = "shaft [" + x + "," + z + "] y37..0=" + col;
        String msg2 = "floor31=" + floor
                + " rim30(" + rim + ") cell=[" + ccx + "," + ccz + "] phase=" + phase
                + " prefab=" + first;
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.shaft.column",
                x, z, Level0Constants.CAP_Y, Component.literal(col.toString())), false);
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.shaft.rim",
                f, Character.toString(floor), u, Component.literal(rim), ccx, ccz, phase, first), false);
        Level0Log.debug("debug shaft by {}: {} | {}", player.getGameProfile().getName(), msg1, msg2);
        return 1;
    }

    /** Single-character block code for {@code debug shaft}; see the legend above. */
    private static char shaftCode(net.minecraft.world.level.block.state.BlockState st) {
        if (st.isAir()) {
            return 'A';
        }
        try {
            if (st.is(com.example.backrooms.block.Blocks.SHAFT_MARKER.get())) {
                return 'M';
            }
            if (st.is(com.example.backrooms.block.Blocks.REALITY_FAILURE_1.get())) {
                return 'K';
            }
            if (st.is(com.example.backrooms.block.Blocks.BUZZING_LAMP.get())
                    || st.is(com.example.backrooms.block.Blocks.STEADY_BUZZING_LAMP.get())
                    || st.is(com.example.backrooms.block.Blocks.TRAP_LAMP.get())
                    || st.is(com.example.backrooms.block.Blocks.BUZZING_LAMP_BROKEN.get())) {
                return 'L';
            }
            if (st.is(com.example.backrooms.block.Blocks.YELLOW_OFFICE_CEILING.get())) {
                return 'C';
            }
            if (st.is(com.example.backrooms.block.Blocks.YELLOW_WALLPAPER_DECORATIVE.get())) {
                return 'D';
            }
            if (st.is(com.example.backrooms.block.Blocks.YELLOW_WALLPAPER.get())) {
                return 'W';
            }
            if (st.is(com.example.backrooms.block.Blocks.CHARRED_WALLPAPER.get())) {
                return 'H';
            }
            if (st.getBlock() instanceof com.example.backrooms.block.WetCarpetBlock) {
                return 'F';
            }
            if (st.getBlock() instanceof com.example.backrooms.block.RealityAnchorBlock) {
                return 'R';
            }
        } catch (Exception e) {
            return '?';
        }
        return '?';
    }

    /** Queue light checks across the full prefab height range, throttled per server tick. */
    private static int debugRelight(CommandContext<CommandSourceStack> ctx, int radiusChunks)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        BlockPos c = player.blockPosition();
        int r = radiusChunks * 16;
        int minY = Math.max(level.getMinBuildHeight(), Level0Constants.BOTTOM_CAP_Y);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Level0Constants.PREFAB_MAX_TOP_Y);
        int minX = Math.max(-Level.MAX_LEVEL_SIZE, c.getX() - r);
        int maxX = Math.min(Level.MAX_LEVEL_SIZE - 1, c.getX() + r);
        int minZ = Math.max(-Level.MAX_LEVEL_SIZE, c.getZ() - r);
        int maxZ = Math.min(Level.MAX_LEVEL_SIZE - 1, c.getZ() + r);
        if (minY > maxY || minX > maxX || minZ > maxZ) {
            source.sendFailure(Component.translatable("commands.backrooms.debug.relight.out_of_bounds"));
            return 0;
        }
        if (!RelightTasks.enqueue(level, new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ))) {
            source.sendFailure(Component.translatable("commands.backrooms.debug.relight.queue_rejected"));
            return 0;
        }
        long n = ((long) maxX - minX + 1) * ((long) maxZ - minZ + 1) * (maxY - minY + 1);
        String msg = "relight queued " + n + " positions, r=" + radiusChunks + " chunks; up to "
                + RelightTasks.CHECKS_PER_TICK + "/tick, unloaded chunks skipped";
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.relight.queued",
                n, radiusChunks, RelightTasks.CHECKS_PER_TICK), false);
        Level0Log.debug("debug relight by {}: {}", player.getGameProfile().getName(), msg);
        return 1;
    }

    /**
     * Restore the deterministic lamp grid at {@code CEIL_Y}: replace extra lamps
     * with ceiling blocks, fill lamp gaps, and remove block entities from broken
     * lamps. Leave prefab areas and unrelated blocks alone. The radius is in
     * chunks around the player (0 checks only the current chunk).
     */
    private static int debugRelamp(CommandContext<CommandSourceStack> ctx, int radiusChunks)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        String style = ModDimensions.styleFor(level.dimension());
        if (style == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        try {
            Level0SaveData data = Level0SaveData.get(level);
            long seed = level.getSeed();
            java.util.function.Function<String, Integer> phases = id -> {
                Level0SaveData.RoomState s = data.peekRoom(id);
                return s != null ? s.phase : 0;
            };
            net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(player.blockPosition());
            int removed = 0;
            int added = 0;
            int chunks = 0;
            for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
                for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                    var access = level.getChunk(cp.x + dx, cp.z + dz,
                            net.minecraft.world.level.chunk.ChunkStatus.FULL, true);
                    if (!(access instanceof net.minecraft.world.level.chunk.LevelChunk chunk)) {
                        continue;
                    }
                    int[] res = com.example.backrooms.world.gen.level0.Level0Lamps.healCeilingChunk(
                            level, chunk, seed, style, phases);
                    removed += res[0];
                    added += res[1];
                    chunks++;
                }
            }
            String msg = "relamp chunks=" + chunks + " removed=" + removed + " added=" + added
                    + " r=" + radiusChunks + " (recheck debug light)";
            Component feedback = Component.translatable("commands.backrooms.debug.relamp",
                    chunks, removed, added, radiusChunks);
            source.sendSuccess(() -> feedback, false);
            Level0Log.debug("debug relamp by {}: {}", player.getGameProfile().getName(), msg);
            return 1;
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    /**
     * Trace humming without a visible source. Count all live lamp block entities
     * in the surrounding chunks, at any height and through walls, and list the
     * nearest ten with distance, block ID, and validity. A one-chunk radius
     * covers a 3x3 area and the full hum range.
     */
    private static int debugHum(CommandContext<CommandSourceStack> ctx, int radiusChunks)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        if (ModDimensions.styleFor(level.dimension()) == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        BlockPos feet = player.blockPosition();
        net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(feet);
        int total = 0;
        int invalid = 0;
        int foreign = 0; // Block entity in the wrong chunk's map (BE leak, invisible hum).
        int below = 0; // y < FLOOR (solid fill or shafts)
        int mid = 0;   // walls, through y=35
        int ceil = 0;  // 36
        int above = 0; // >36 (towers)
        java.util.List<String> rows = new java.util.ArrayList<>();
        for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
            for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                var access = level.getChunk(cp.x + dx, cp.z + dz,
                        net.minecraft.world.level.chunk.ChunkStatus.FULL, false);
                if (!(access instanceof net.minecraft.world.level.chunk.LevelChunk chunk)) {
                    continue;
                }
                net.minecraft.world.level.ChunkPos host = chunk.getPos();
                for (java.util.Map.Entry<BlockPos, net.minecraft.world.level.block.entity.BlockEntity> e
                        : chunk.getBlockEntities().entrySet()) {
                    if (!(e.getValue() instanceof com.example.backrooms.block.entity.LampBlockEntity lamp)) {
                        continue;
                    }
                    BlockPos wpos = e.getKey();
                    total++;
                    boolean isForeign = wpos.getX() < host.getMinBlockX() || wpos.getX() > host.getMaxBlockX()
                            || wpos.getZ() < host.getMinBlockZ() || wpos.getZ() > host.getMaxBlockZ();
                    if (isForeign) foreign++;
                    int y = wpos.getY();
                    if (y < Level0Constants.FLOOR_Y) below++;
                    else if (y <= Level0Constants.WALL_MAX_Y) mid++;
                    else if (y == Level0Constants.CEIL_Y) ceil++;
                    else above++;
                    net.minecraft.world.level.block.state.BlockState st =
                            level.getBlockState(wpos);
                    boolean valid = lamp.getType().isValid(st);
                    if (!valid) invalid++;
                    double d = Math.sqrt(feet.distSqr(wpos));
                    String blockName = st.getBlock().toString();
                    int cut = blockName.lastIndexOf('.');
                    if (cut < 0) cut = blockName.lastIndexOf(':');
                    String shortName = cut >= 0 ? blockName.substring(cut + 1) : blockName;
                    rows.add(String.format(java.util.Locale.ROOT,
                            "%s d=%.1f valid=%s%s flick=%s snd=%d flk=%d trap=%d host=[%d,%d]",
                            wpos.toShortString(), d, valid, isForeign ? " FOREIGN" : "",
                            lamp.isCanFlicker(),
                            lamp.getSoundCooldown(), lamp.getFlickerCooldown(),
                            lamp.getTrapCheckCooldown(), host.x, host.z) + " " + shortName);
                }
            }
        }
        rows.sort(java.util.Comparator.comparingDouble(s -> {
            int i = s.indexOf("d=");
            int j = s.indexOf(' ', i);
            return Double.parseDouble(s.substring(i + 2, j));
        }));
        String head = "hum BE=" + total + " invalid=" + invalid + " foreign=" + foreign
                + " y(<31)=" + below + " y(32-35)=" + mid + " y36=" + ceil + " y(>36)=" + above
                + " r=" + radiusChunks + " at " + feet.toShortString();
        Component feedback = Component.translatable("commands.backrooms.debug.hum",
                feet.toShortString(), radiusChunks, total, invalid, foreign, below, mid, ceil, above);
        source.sendSuccess(() -> feedback, false);
        int shown = 0;
        // These are raw diagnostic rows; use the same fields in chat and in the server log.
        for (String r : rows) {
            if (shown >= 10) break;
            source.sendSuccess(() -> Component.literal("  " + r), false);
            shown++;
        }
        if (rows.size() > 10) {
            source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.hum.more",
                    rows.size() - 10), false);
        }
        Level0Log.debug("debug hum by {}: {} | {}", player.getGameProfile().getName(), head,
                String.join(" ; ", rows));
        return 1;
    }

    /**
     * Map of the chunk ceiling for lamp diagnostics. Rows are z=0..15 and columns
     * are x=0..15. {@code Z/z} is buzzing, {@code S/s} steady, {@code T/t} trap
     * (uppercase with a block entity, lowercase without); {@code B} is a broken
     * lamp, {@code !} a broken lamp with a block entity, and {@code +} an orphaned
     * block entity. A space marks air and {@code .} other non-lamp blocks.
     * Totals cover lamps, block entities, orphans, and missing block entities.
     */
    private static int debugLamps(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        if (ModDimensions.styleFor(level.dimension()) == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(player.blockPosition());
        var access = level.getChunk(cp.x, cp.z, net.minecraft.world.level.chunk.ChunkStatus.FULL, false);
        if (!(access instanceof net.minecraft.world.level.chunk.LevelChunk chunk)) {
            source.sendFailure(Component.translatable("commands.backrooms.debug.lamps.chunk_not_loaded"));
            return 0;
        }
        var buzz = com.example.backrooms.block.Blocks.BUZZING_LAMP.get();
        var steady = com.example.backrooms.block.Blocks.STEADY_BUZZING_LAMP.get();
        var trap = com.example.backrooms.block.Blocks.TRAP_LAMP.get();
        var broken = com.example.backrooms.block.Blocks.BUZZING_LAMP_BROKEN.get();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        StringBuilder map = new StringBuilder();
        int lamps = 0;
        int bes = 0;
        int orphan = 0;
        int missing = 0;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int wx = cp.getMinBlockX() + x;
                int wz = cp.getMinBlockZ() + z;
                net.minecraft.world.level.block.state.BlockState st =
                        level.getBlockState(pos.set(wx, Level0Constants.CEIL_Y, wz));
                boolean hasBe = chunk.getBlockEntity(pos) instanceof
                        com.example.backrooms.block.entity.LampBlockEntity;
                char c;
                if (st.is(buzz)) {
                    lamps++;
                    c = 'Z';
                    if (hasBe) bes++;
                    else {
                        c = 'z';
                        missing++;
                    }
                } else if (st.is(steady)) {
                    lamps++;
                    c = 'S';
                    if (hasBe) bes++;
                    else {
                        c = 's';
                        missing++;
                    }
                } else if (st.is(trap)) {
                    lamps++;
                    c = 'T';
                    if (hasBe) bes++;
                    else {
                        c = 't';
                        missing++;
                    }
                } else if (st.is(broken)) {
                    lamps++;
                    if (hasBe) {
                        c = '!';
                        bes++;
                    } else {
                        c = 'B';
                    }
                } else if (st.isAir()) {
                    c = hasBe ? '+' : ' ';
                    if (hasBe) {
                        orphan++;
                        bes++;
                    }
                } else {
                    c = hasBe ? '+' : '.';
                    if (hasBe) {
                        orphan++;
                        bes++;
                    }
                }
                map.append(c);
            }
            map.append('\n');
        }
        String head = "lamps chunk=[" + cp.x + "," + cp.z + "] lamps=" + lamps
                + " be=" + bes + " orphan=" + orphan + " missing=" + missing;
        Component feedback = Component.translatable("commands.backrooms.debug.lamps",
                cp.x, cp.z, lamps, bes, orphan, missing, Component.literal(map.toString().trim()));
        source.sendSuccess(() -> feedback, false);
        Level0Log.debug("debug lamps by {}: {} map=\n{}", player.getGameProfile().getName(), head, map);
        return 1;
    }

    /**
     * Dump the cell's room rectangle, edge slots, and hall spans. To report an
     * unexpected wall, run this at the affected spot and include the output,
     * coordinates, and world seed ({@code /seed}). See {@code Level0Debug.describeGeom}
     * for the full token legend.
     * {@code rect} gives cell-relative room bounds with exclusive upper limits
     * (spawn: [1,1..31,31]). {@code prefab} is the current cell's claim
     * ({@code -} for procedural/spawn; otherwise ID, size, rotation, flags, rarity,
     * and optional depth {@code dN} and lift {@code lN}).
     * {@code part} records partition status ({@code off}, {@code skip-prefab},
     * or {@code none}) or NS/EW wall offsets with three-block passages ({@code p}),
     * lowered openings ({@code l}, height 33/34), and ground-layer decor ({@code d}).
     * On each E/S/W/N edge, {@code x} means closed and {@code =in} means inside
     * the prefab footprint. Otherwise {@code p=N} is the slot's center offset,
     * followed by {@code =door} for a merged wall/door with a two-block gap,
     * {@code =neck} for a 3x4 throat on a short edge ({@code L <= 5}), or a hall mode
     * and inclusive crosswise span. With far inset off, {@code m0} uses a one-row
     * entrance (75%) and {@code m2} extends the full length (25%).
     * {@code snapLo/Hi} indicate a span pulled to a procedural room to retain a
     * one-block wall. {@code +mouth} widens the tip with room flooring,
     * {@code +stretch} extends the exit, and {@code +dog} adds an L-shaped
     * connector to a slot that misses the room.
     * {@code +tail0/1} is a short tail without mouth/stretch; {@code +over} denotes
     * overlap into the far room (normal at spawn). {@code +tailNguard} means the
     * stretch was suppressed (three or more rows is normal; {@code +TAIL2!guard}
     * violates the one-or-three-plus rule). {@code +tailNprefab} is an unstretched
     * tail to a prefab, and {@code =clipped(mX)} means only the throat remains.
     * Column tokens (e.g. {@code +col2r[2g3,2g3]}) show the slot's union component,
     * including row count, base size, and gap. Hall spans skip clipping against
     * prefabs, and door dressing does not touch prefab walls. The {@code lamps}
     * token lists room and slot modes: {@code n} normal rolls, {@code D} dark,
     * {@code B} all broken, {@code T} all traps, {@code m} merged.
     * A short W/N exit can show {@code =neck} while the neighbor's E/S side builds
     * the mouth or stretch. Neighbor phases affect spans and tails, not slot offsets.
     */
    private static int debugGeom(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        if (ModDimensions.styleFor(level.dimension()) == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        BlockPos p = player.blockPosition();
        int ccx = Level0Layout.cellOf(p.getX());
        int ccz = Level0Layout.cellOf(p.getZ());
        Level0SaveData data = Level0SaveData.get(level);
        Level0SaveData.RoomState prs = data.peekRoom(Level0Layout.roomId(ccx, ccz));
        int phase = prs != null ? prs.phase : 0;
        // Bind the level config: describeGeom reads its settings through cfg().
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        String geom;
        try {
            geom = com.example.backrooms.world.gen.level0.Level0Debug.describeGeom(
                    level.getSeed(), ccx, ccz, phase,
                    id -> {
                        Level0SaveData.RoomState s = data.peekRoom(id);
                        return s != null ? s.phase : 0;
                    });
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
        String msg = "cell=[" + ccx + "," + ccz + "] " + geom;
        source.sendSuccess(() -> Component.translatable("commands.backrooms.debug.geom",
                ccx, ccz, Component.literal(geom)), false);
        Level0Log.debug("debug geom by {}: {}", player.getGameProfile().getName(), msg);
        return 1;
    }

    /**
     * Prefab equivalent of {@code /locate}. Targets are NBT basenames
     * ({@code pillar_room}) or rarity IDs ({@code f_common}). Search from the
     * player's cell using current saved phases, without creating room entries.
     * Skip spawn, disabled or {@code f_zero} prefabs, unknown IDs, over-cap
     * footprints, and missing templates. With {@code tp}, require a safe spot
     * near the footprint center. Report the found phase: regeneration can change
     * the result, so recheck with {@code debug geom}.
     */
    private static int locatePrefab(CommandContext<CommandSourceStack> ctx, int radiusCells, boolean teleport)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        String style = ModDimensions.styleFor(level.dimension());
        if (style == null) {
            source.sendFailure(notBackroomsDimension(level));
            return 0;
        }
        String target = StringArgumentType.getString(ctx, "target").trim().toLowerCase(java.util.Locale.ROOT);
        com.example.backrooms.config.PrefabRarity rarity = null;
        for (com.example.backrooms.config.PrefabRarity r : com.example.backrooms.config.PrefabRarity.values()) {
            if (r.yamlName().equals(target)) {
                rarity = r;
                break;
            }
        }
        String id = rarity != null ? null : target;
        if (rarity == com.example.backrooms.config.PrefabRarity.F_ZERO) {
            source.sendFailure(Component.translatable("commands.backrooms.locate.rarity_disabled", target));
            return 0;
        }
        // Bind the dimension's config and manifest to resolve prefabs as generation does.
        com.example.backrooms.config.BackroomsConfig.bind(
                com.example.backrooms.config.BackroomsConfig.levelForDimension(level.dimension()));
        com.example.backrooms.config.BackroomsConfig.bindManifest(
                com.example.backrooms.config.BackroomsConfig.manifestForDimension(level.dimension()));
        try {
            BlockPos ppos = player.blockPosition();
            int pccx = Level0Layout.cellOf(ppos.getX());
            int pccz = Level0Layout.cellOf(ppos.getZ());
            Level0SaveData data = Level0SaveData.get(level);
            var templates = level.getStructureManager();
            long seed = level.getSeed();
            double bestD2 = Double.MAX_VALUE;
            int bestCx = 0;
            int bestCz = 0;
            int bestPhase = 0;
            String bestId = null;
            com.example.backrooms.config.PrefabRarity bestRar = null;
            int[] bestFp = null;
            for (int dx = -radiusCells; dx <= radiusCells; dx++) {
                for (int dz = -radiusCells; dz <= radiusCells; dz++) {
                    int ccx = pccx + dx;
                    int ccz = pccz + dz;
                    if (Level0Layout.isSpawnCell(ccx, ccz)) {
                        continue;
                    }
                    Integer saved = data.peekPhase(Level0Layout.roomId(ccx, ccz));
                    int phase = saved != null ? saved : 0;
                    float f = Level0Seeds.firstFloatOf(seed, ccx, ccz, phase);
                    var prefab = Level0Prefabs.resolvePrefabCell(seed, ccx, ccz, phase, f);
                    if (prefab.isEmpty()) {
                        continue;
                    }
                    var entry = Level0Prefabs.resolvePrefabEntry(seed, ccx, ccz, phase, f);
                    String foundId;
                    com.example.backrooms.config.PrefabRarity foundRar;
                    if (entry.isPresent()) {
                        foundId = entry.get().id;
                        foundRar = entry.get().rarity;
                    } else {
                        // Legacy fallback has no rarity; match by ID only.
                        foundId = com.example.backrooms.world.gen.PrefabRooms.shortId(prefab.get());
                        foundRar = null;
                    }
                    if (rarity != null) {
                        if (foundRar != rarity) {
                            continue;
                        }
                    } else if (!foundId.equals(id)) {
                        continue;
                    }
                    int[] fp = Level0Prefabs.prefabFootprintOf(seed, ccx, ccz, phase);
                    if (fp == null) {
                        continue; // Over the cap; the cell generates procedurally.
                    }
                    if (!Level0PrefabPlace.prefabTemplateReady(templates, prefab.get())) {
                        continue; // Missing or incompatible template; the cell generates procedurally.
                    }
                    double cx = (fp[0] + fp[2]) / 2.0;
                    double cz = (fp[1] + fp[3]) / 2.0;
                    double ddx = cx - (ppos.getX() + 0.5);
                    double ddz = cz - (ppos.getZ() + 0.5);
                    double d2 = ddx * ddx + ddz * ddz;
                    if (d2 < bestD2) {
                        bestD2 = d2;
                        bestCx = ccx;
                        bestCz = ccz;
                        bestPhase = phase;
                        bestId = foundId;
                        bestRar = foundRar;
                        bestFp = fp;
                    }
                }
            }
            if (bestId == null) {
                Component hint = null;
                if (id != null) {
                    var known = com.example.backrooms.world.gen.PrefabRooms.byShortId(id);
                    var listed = com.example.backrooms.config.BackroomsConfig.currentManifest().get(id);
                    if (listed == null || known.isEmpty()) {
                        hint = Component.translatable("commands.backrooms.locate.unknown_prefab");
                    } else if (!listed.enabled
                            || listed.rarity == com.example.backrooms.config.PrefabRarity.F_ZERO) {
                        hint = Component.translatable("commands.backrooms.locate.prefab_disabled");
                    }
                }
                source.sendFailure(hint == null
                        ? Component.translatable("commands.backrooms.locate.not_found", target, radiusCells)
                        : Component.translatable("commands.backrooms.locate.not_found_with_hint",
                                target, radiusCells, hint));
                return 0;
            }
            double cx = (bestFp[0] + bestFp[2]) / 2.0;
            double cz = (bestFp[1] + bestFp[3]) / 2.0;
            long dist = Math.round(Math.sqrt(bestD2));
            String rar = bestRar != null ? bestRar.yamlName() : "legacy";
            String msg = "Located " + bestId + " (" + rar + "): cell=[" + bestCx + "," + bestCz + "]"
                    + " phase=" + bestPhase + " center=[" + (int) cx + ", " + (int) cz + "] ~" + dist + " blocks";
            Object rarityName = bestRar != null ? rar : Component.translatable("commands.backrooms.locate.legacy");
            Component found = Component.translatable("commands.backrooms.locate.found",
                    bestId, rarityName, bestCx, bestCz, bestPhase, (int) cx, (int) cz, dist);
            if (!teleport) {
                source.sendSuccess(() -> Component.translatable("commands.backrooms.locate.recheck", found), false);
            } else {
                Optional<Vec3> safe = TeleportDestinations.findSafeSpot(level, (int) cx, (int) cz, 12,
                        Level0Constants.WALL_MIN_Y, Level0Constants.WALL_MAX_Y - 1);
                if (safe.isEmpty()) {
                    source.sendFailure(Component.translatable("commands.backrooms.locate.no_safe_destination", found));
                    return 0;
                }
                Vec3 dest = safe.get();
                player.teleportTo(level, dest.x, dest.y, dest.z,
                        player.getYRot(), player.getXRot());
                BlockPos block = BlockPos.containing(dest);
                source.sendSuccess(() -> Component.translatable("commands.backrooms.locate.teleported",
                        found, block.getX(), block.getY(), block.getZ()), true);
            }
            Level0Log.debug("locate by {}: {} tp={}", player.getGameProfile().getName(), msg, teleport);
            return 1;
        } finally {
            com.example.backrooms.config.BackroomsConfig.unbind();
        }
    }

    /** Suggest enabled prefab IDs from the dimension's manifest and all rarities except {@code f_zero}. */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestLocateTargets(
            CommandContext<CommandSourceStack> ctx,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        java.util.Set<String> cands = new java.util.TreeSet<>();
        ServerLevel lvl = ctx.getSource().getLevel();
        if (ModDimensions.styleFor(lvl.dimension()) != null) {
            var mf = com.example.backrooms.config.BackroomsConfig.manifestForDimension(lvl.dimension());
            for (var e : mf.entries().values()) {
                if (e.enabled) {
                    cands.add(e.id);
                }
            }
        }
        for (com.example.backrooms.config.PrefabRarity r : com.example.backrooms.config.PrefabRarity.values()) {
            if (r != com.example.backrooms.config.PrefabRarity.F_ZERO) {
                cands.add(r.yamlName());
            }
        }
        return SharedSuggestionProvider.suggest(cands, builder);
    }
}

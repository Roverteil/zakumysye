package com.example.backrooms.seclusion;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static com.example.backrooms.seclusion.SeclusionStateTest.check;

/** Validates both halves of the version-specific read-only tracker bridge, without launching Forge/server. */
public final class SeclusionTrackingLayoutTest {
    public static void main(String[] args) throws Exception {
        Class<?> tracked = Class.forName("net.minecraft.server.level.ChunkMap$TrackedEntity");
        check(Int2ObjectMap.class.isAssignableFrom(ChunkMap.class.getDeclaredField("entityMap").getType()), "entity map type");
        check(Set.class.isAssignableFrom(tracked.getDeclaredField("seenBy").getType()), "seenBy type");
        check(tracked.getDeclaredField("serverEntity").getType() == ServerEntity.class, "server tracker type");
        check(ServerEntity.class.getDeclaredField("positionCodec").getType() == VecDeltaCodec.class, "delta codec type");
        check(VecDeltaCodec.class.getDeclaredField("base").getType() == Vec3.class, "immutable base type");
        if (args.length != 1) throw new IllegalArgumentException("Pass existing build/createMcpToSrg/output.tsrg");
        Map<String, Map<String, String>> mappings = new HashMap<>();
        String owner = null;
        for (String line : Files.readAllLines(Path.of(args[0]))) {
            if (!line.startsWith("\t")) {
                owner = line.split(" ")[0];
            } else if (line.startsWith("\t") && !line.startsWith("\t\t")) {
                String[] fields = line.trim().split(" ");
                if (fields.length == 2 && fields[1].startsWith("f_")) {
                    mappings.computeIfAbsent(owner, key -> new HashMap<>()).put(fields[0], fields[1]);
                }
            }
        }
        field(mappings, "net/minecraft/server/level/ChunkMap", "entityMap", "f_140150_");
        field(mappings, "net/minecraft/server/level/ChunkMap$TrackedEntity", "seenBy", "f_140475_");
        field(mappings, "net/minecraft/server/level/ChunkMap$TrackedEntity", "serverEntity", "f_140471_");
        field(mappings, "net/minecraft/server/level/ServerEntity", "positionCodec", "f_214995_");
        field(mappings, "net/minecraft/network/protocol/game/VecDeltaCodec", "base", "f_238015_");
        System.out.println("SeclusionTrackingLayoutTest PASS (mapped types + production SRG names)");
    }

    private static void field(Map<String, Map<String, String>> mappings, String owner, String field, String srg) {
        check(srg.equals(mappings.getOrDefault(owner, Map.of()).get(field)), "SRG mapping " + owner + "." + field);
    }
}

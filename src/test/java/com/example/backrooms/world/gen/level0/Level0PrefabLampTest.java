package com.example.backrooms.world.gen.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.config.PrefabManifest;
import com.example.backrooms.config.YamlMini;
import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.gen.PrefabRooms;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Function;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;

public final class Level0PrefabLampTest {
    public static void main(String[] args) throws IOException {
        GenerationTestSupport.bootstrap();
        var entries = read("structures.yml");
        BackroomsConfig.bind(LevelConfig.fromMap(read("level0.yml"), "level0"));
        BackroomsConfig.bindManifest(PrefabManifest.fromRoots(entries, entries, "level0", true));
        try {
            checkProtection(new Owner(16, -17), "spiral_tower", 520, -530, true);
            // This block is in a horizontal corridor slice outside its owner cell.
            checkProtection(new Owner(9, 633), "long_corridor", 282, 20271, false);
        } finally {
            BackroomsConfig.unbind();
        }
        System.out.println("Level0PrefabLampTest: PASS (accepted tall and ordinary prefab lamp protection)");
    }

    private static void checkProtection(Owner owner, String id, int x, int z, boolean shell) {
        int minX = Math.floorDiv(x, 16) * 16, minZ = Math.floorDiv(z, 16) * 16;
        var rect = new Rect(minX, minZ, minX + 16, minZ + 16);
        Function<String, Integer> phases = key -> 0;
        for (boolean ready : new boolean[]{true, false}) {
            var plan = new Level0PrefabSlices(0, phases, prefab -> ready || !PrefabRooms.shortId(prefab).equals(id));
            plan.run(() -> {
                var accepted = plan.accepted(owner.x(), owner.z());
                check(ready ? accepted != null && PrefabRooms.shortId(accepted.prefab()).equals(id)
                                && accepted.footprint().contains(x, z) : accepted == null,
                        "Unexpected accepted claim for " + id);
                var modes = new Level0Lamps.ModePlans(0, phases).atChunk(minX, minZ);
                check(Level0Lamps.permitsGridLamp(modes, x, z) == !(shell && ready),
                        "Only an accepted tall shell disables lamps even without the chunk mask");
                plan.protect(rect, plan.intersecting(rect));
                check(Level0Lamps.permitsGridLamp(modes, x, z) != ready,
                        "A rejected claim must not reserve the lamp grid; an accepted NBT slice must");
            });
        }
    }

    private static Map<String, Object> read(String resource) throws IOException {
        try (var stream = Level0PrefabLampTest.class.getClassLoader()
                .getResourceAsStream("backrooms_config_defaults/levels/level0/" + resource)) {
            if (stream == null) throw new IOException("Missing " + resource);
            return YamlMini.read(new String(stream.readAllBytes(), StandardCharsets.UTF_8), resource);
        }
    }
}

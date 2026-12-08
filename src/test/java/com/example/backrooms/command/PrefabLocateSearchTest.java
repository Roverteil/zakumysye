package com.example.backrooms.command;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.config.PrefabManifest;
import com.example.backrooms.config.PrefabRarity;
import com.example.backrooms.config.YamlMini;
import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.gen.Level0ChunkGenerator;
import com.example.backrooms.world.gen.PrefabRooms;
import com.example.backrooms.world.gen.level0.Level0CellMath;
import com.example.backrooms.world.gen.level0.Level0Debug;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import com.example.backrooms.world.gen.level0.Level0Prefabs;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.function.Function;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;

public final class PrefabLocateSearchTest {
    private static final long SEED = 0;
    private static final Owner CORRIDOR = new Owner(9, 633);
    private static final Rect FOOTPRINT = new Rect(280, 20267, 328, 20277);
    private static final Rect PROCEDURAL = new Rect(290, 20259, 306, 20278);
    private static final String ID = "long_corridor";
    private static final Function<String, Integer> PHASE_ZERO = id -> 0;

    public static void main(String[] args) throws IOException {
        GenerationTestSupport.bootstrap();
        var settings = LevelConfig.fromMap(read("level0.yml"), "level0");
        var entries = read("structures.yml");
        var bundled = PrefabManifest.fromRoots(entries, entries, "level0", true);
        BackroomsConfig.bind(settings);
        BackroomsConfig.bindManifest(bundled);
        try {
            templateValidation(bundled);
            protectedSpawn(bundled);
        } finally {
            BackroomsConfig.unbind();
        }
        var entriesForOverlap = Map.<String, Object>of(ID, Map.of("rarity", "f_epic", "enabled", true));
        var overlap = PrefabManifest.fromRoots(entriesForOverlap, entriesForOverlap, "level0", true);
        BackroomsConfig.bind(settings);
        BackroomsConfig.bindManifest(overlap);
        try {
            overlap(overlap);
        } finally {
            BackroomsConfig.unbind();
        }
        System.out.println("PrefabLocateSearchTest: PASS (NBT validation, diagnostics, spawn, overlap and locate)");
    }

    private static void templateValidation(PrefabManifest manifest) throws IOException {
        Path root = Files.createTempDirectory("backrooms-prefab-queries-");
        try (var storage = LevelStorageSource.createDefault(root).createAccess("test")) {
            var dir = storage.getLevelPath(LevelResource.GENERATED_DIR).resolve("backrooms/structures/level0");
            Files.createDirectories(dir);
            NbtIo.writeCompressed(template("wallpaper_village"), dir.resolve("wallpaper_village.nbt").toFile());
            assertCorridor(plan(storage), manifest, false, "missing");

            var file = dir.resolve(ID + ".nbt");
            var tag = template(ID);
            NbtIo.writeCompressed(tag, file.toFile());
            assertCorridor(plan(storage), manifest, true, "valid");

            tag.getList("size", Tag.TAG_INT).set(1, IntTag.valueOf(7));
            NbtIo.writeCompressed(tag, file.toFile());
            assertCorridor(plan(storage), manifest, false, "wrong height");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static CompoundTag template(String id) throws IOException {
        var tag = new CompoundTag();
        try (var stream = PrefabLocateSearchTest.class.getClassLoader()
                .getResourceAsStream("data/backrooms/structures/level0/" + id + ".nbt")) {
            if (stream == null) throw new IOException("Missing bundled template " + id);
            tag.put("size", NbtIo.readCompressed(stream).getList("size", Tag.TAG_INT).copy());
        }
        // Only the size is relevant; no Forge block registry is needed for an empty template.
        tag.put("palette", new ListTag());
        tag.put("blocks", new ListTag());
        return tag;
    }

    private static Level0PrefabSlices plan(LevelStorageSource.LevelStorageAccess storage) {
        var templates = new StructureTemplateManager(ResourceManager.Empty.INSTANCE, storage,
                DataFixers.getDataFixer(), BuiltInRegistries.BLOCK.asLookup());
        return Level0ChunkGenerator.prefabPlan(templates, SEED, PHASE_ZERO);
    }

    private static void assertCorridor(Level0PrefabSlices plan, PrefabManifest manifest, boolean accepted, String label) {
        int x = CORRIDOR.x(), z = CORRIDOR.z();
        var found = PrefabLocateSearch.nearest(plan, manifest, true, 303, 20271, 0, ID, null);
        check((found != null) == accepted, label + ": locate disagrees with template readiness");
        if (accepted) {
            check(found.slice().footprint().equals(FOOTPRINT) && found.rarity() == PrefabRarity.F_EPIC,
                    label + ": locate lost the accepted footprint or rarity");
        }
        var epic = PrefabLocateSearch.nearest(plan, manifest, true, 303, 20271, 8, null, PrefabRarity.F_EPIC);
        check(epic != null && epic.id().equals(accepted ? ID : "wallpaper_village"),
                label + ": invalid NBT must not displace another prefab of the same rarity: " + epic);
        plan.call(() -> {
            var description = Level0Debug.describeCell(SEED, x, z, 0, PHASE_ZERO);
            var geom = Level0Debug.describeGeom(SEED, x, z, 0, PHASE_ZERO);
            var prefab = Level0Prefabs.describePrefab(SEED, x, z, 0);
            check(prefab.startsWith(accepted ? ID + " 48x10" : "-"), label + ": wrong prefab " + prefab);
            String token = accepted ? "prefab=[long_corridor " : "prefab=[-]";
            check(description.contains(token) && geom.contains(token), label + ": debug mismatch");
            check(description.contains("W==in") == accepted, label + ": stale internal edge");
            check(Arrays.equals(Level0CellMath.roomRectOf(SEED, x, z, 0),
                    (accepted ? FOOTPRINT : PROCEDURAL).bounds()), label + ": wrong room rectangle");
            return null;
        });
        check(Level0PrefabSlices.active(SEED) == null, "Query leaked its slice scope");
    }

    private static void protectedSpawn(PrefabManifest manifest) {
        var nearSpawn = new Owner(0, -2);
        Function<String, Integer> phases = key -> key.equals(nearSpawn.id()) ? 28 : 0;
        var plan = new Level0PrefabSlices(SEED, phases, prefab -> true);
        var candidate = Level0Prefabs.effectivePrefabOf(SEED, nearSpawn.x(), nearSpawn.z(), 28).orElseThrow();
        check(PrefabRooms.shortId(candidate).equals("mirror_palace"), "Spawn regression fixture moved");
        check(PrefabLocateSearch.nearest(plan, manifest, true, 15, -48, 0, "mirror_palace", null) == null,
                "The candidate's write margin intersects protected spawn");
    }

    private static void overlap(PrefabManifest manifest) {
        var winner = new Owner(-9, -633);
        var loser = new Owner(-8, -633);
        Function<String, Integer> phases = key -> key.equals(winner.id()) ? 269 : 681;
        var plan = new Level0PrefabSlices(SEED, phases, prefab -> true);
        check(plan.raw(loser) != null && plan.accepted(loser.x(), loser.z()) == null, "Overlap fixture moved");
        check(PrefabLocateSearch.nearest(plan, manifest, true, -241, -20241, 0, ID, null) == null,
                "Locate returned the rejected nearby candidate");
        for (boolean byRarity : new boolean[]{false, true}) {
            var found = PrefabLocateSearch.nearest(plan, manifest, true, -241, -20241, 1,
                    byRarity ? null : ID, byRarity ? PrefabRarity.F_EPIC : null);
            check(found != null && found.slice().owner().equals(winner) && found.slice().phase() == 269,
                    "Locate did not continue to the accepted candidate: " + found);
        }
    }

    private static Map<String, Object> read(String resource) throws IOException {
        try (var stream = PrefabLocateSearchTest.class.getClassLoader()
                .getResourceAsStream("backrooms_config_defaults/levels/level0/" + resource)) {
            if (stream == null) throw new IOException("Missing " + resource);
            return YamlMini.read(new String(stream.readAllBytes(), StandardCharsets.UTF_8), resource);
        }
    }
}

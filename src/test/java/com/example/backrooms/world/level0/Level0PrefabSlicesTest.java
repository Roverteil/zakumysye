package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import com.example.backrooms.config.LevelConfig;
import com.example.backrooms.config.PrefabManifest;
import com.example.backrooms.config.YamlMini;
import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.gen.PrefabRooms;
import com.example.backrooms.world.gen.level0.Level0PrefabSliceStamp;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Rect;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;

public final class Level0PrefabSlicesTest {
    private static final long SEED = 0;
    private static final Owner CORRIDOR = new Owner(9, 633);
    private static final Rect FOOTPRINT = new Rect(280, 20267, 328, 20277);

    public static void main(String[] args) throws IOException {
        GenerationTestSupport.bootstrap();
        String root = "backrooms_config_defaults/levels/level0/";
        var structures = read(root + "structures.yml");
        var manifest = PrefabManifest.fromRoots(structures, structures, "level0", true);
        var settings = read(root + "level0.yml");
        BackroomsConfig.bind(LevelConfig.fromMap(settings, "level0"));
        BackroomsConfig.bindManifest(manifest);
        try {
            longCorridor();
        } finally {
            BackroomsConfig.unbind();
        }
        var noMargin = new HashMap<>(settings);
        noMargin.put("regen", Map.of("resetMargin", 0));
        BackroomsConfig.bind(LevelConfig.fromMap(noMargin, "level0"));
        BackroomsConfig.bindManifest(manifest);
        try {
            bumpGuards();
        } finally {
            BackroomsConfig.unbind();
        }
        var synthetic = Map.<String, Object>of("long_corridor",
                Map.of("enabled", true, "rarity", "f_epic"));
        BackroomsConfig.bind(LevelConfig.fromMap(settings, "level0"));
        BackroomsConfig.bindManifest(PrefabManifest.fromRoots(synthetic, synthetic, "level0", true));
        try {
            conflicts();
        } finally {
            BackroomsConfig.unbind();
        }
        slimeCleanupBounds();
        System.out.println("Level0PrefabSlicesTest: PASS");
    }

    private static void slimeCleanupBounds() {
        var oldTallPrefab = new Level0SliceRegen.Region(new Rect(-16, 8, -8, 24), 24, 50, 37, true);
        AABB bounds = oldTallPrefab.boundsForRecarve(false);
        check(bounds.intersects(-8.1, 50, 8.5, -7.5, 50.5, 9.5), "Hitbox crosses the replaced slice edge");
        check(!bounds.intersects(-8, 50, 8.5, -7.5, 50.5, 9.5), "Adjacent hitbox is outside the write set");
        check(!bounds.intersects(-15, 51, 8.5, -14, 52, 9.5), "Space above the old prefab is untouched");
        check(!bounds.intersects(-15, 0, 8.5, -14, 1, 9.5), "Split mass leaves the deep base intact");
        check(oldTallPrefab.boundsForRecarve(true).intersects(-15, 0, 8.5, -14, 1, 9.5),
                "Full base restoration includes the bottom cap");
        var newTallPrefab = new Level0SliceRegen.Region(new Rect(-16, 8, -8, 24), 30, 37, 50, true);
        check(newTallPrefab.boundsForRecarve(false).maxY == bounds.maxY, "New tall prefab is also covered");
    }

    private static void bumpGuards() {
        var ready = new Level0PrefabSlices(SEED, id -> 0, prefab -> true);
        var missing = new Level0PrefabSlices(SEED, id -> 0,
                prefab -> !PrefabRooms.shortId(prefab).equals("long_corridor"));
        var data = new Level0SaveData();
        var withdrawn = transition(ready, missing);
        var incoming = transition(missing, ready);
        var absent = transition(missing, missing);
        data.addAnchor(new BlockPos(247, 32, 20271), 1);
        check(!Level0Instability.isWriteSetFrozen(data, withdrawn), "No extra halo outside the protected chunks");
        data.addAnchor(new BlockPos(280, 32, 20271), 0);
        check(Arrays.equals(withdrawn.currentRoom(SEED), FOOTPRINT.bounds()), "Old accepted prefab lost its room");
        check(Arrays.equals(incoming.currentRoom(SEED), new int[]{290, 20259, 306, 20278}),
                "A rejected old prefab supplied the room bounds");
        check(Level0Instability.isWriteSetFrozen(data, withdrawn), "Do not ignore the old accepted claim");
        check(Level0Instability.isWriteSetFrozen(data, incoming), "Do not ignore the proposed accepted claim");
        check(!Level0Instability.isWriteSetFrozen(data, absent), "A missing prefab expanded the anchor guard");
    }

    private static Level0Instability.Transition transition(Level0PrefabSlices before, Level0PrefabSlices after) {
        return new Level0Instability.Transition(CORRIDOR, 0, before, after, id -> 0, id -> 0,
                Rect.cell(CORRIDOR), Level0SliceRegen.impact(CORRIDOR, 0, before, after));
    }

    private static void longCorridor() {
        var before = new Level0PrefabSlices(SEED, id -> 0, prefab -> true);
        var slice = before.accepted(CORRIDOR.x(), CORRIDOR.z());
        check(slice != null && PrefabRooms.shortId(slice.prefab()).equals("long_corridor"),
                "The GEO-02 fixture must retain its selected prefab");
        check(slice.footprint().equals(FOOTPRINT), "The corridor footprint moved");
        var after = new Level0PrefabSlices(SEED, id -> id.equals(CORRIDOR.id()) ? 1 : 0, prefab -> true);
        Rect impact = Level0SliceRegen.impact(CORRIDOR, 2, before, after);
        List<ChunkPos> chunks = new ArrayList<>();
        for (int x = 17; x <= 20; x++) {
            for (int z = 1266; z <= 1267; z++) chunks.add(new ChunkPos(x, z));
        }
        Map<ChunkPos, Level0PrefabSliceStamp> first = new HashMap<>();
        var data = new Level0SaveData();
        for (ChunkPos pos : chunks) {
            Rect chunk = Rect.chunk(pos);
            var old = before.stamps(chunk);
            var stamp = old.get(CORRIDOR);
            check(stamp != null && stamp.phase() == 0, "Missing phase-zero corridor slice: " + pos);
            first.put(pos, stamp);
            data.setPrefabSlices(pos.toLong(), old);
            var next = after.stamps(chunk);
            check(!old.equals(next), "Bump did not change this slice: " + pos);
            check(impact.intersects(chunk), "Bump missed this slice: " + pos);
            Owner owner = Level0SliceRegen.owner(pos);
            var reset = Level0SliceRegen.regions(chunk, null, owner, old, next);
            check(reset.stream().anyMatch(r -> r.rect().equals(stamp.writes().intersection(chunk))
                    && r.resetRequired()), "Old slice was not reset: " + pos);
            if (!owner.equals(CORRIDOR) && !old.containsKey(owner) && !next.containsKey(owner)) {
                check(reset.stream().noneMatch(r -> r.rect().equals(chunk)),
                        "A foreign slice unnecessarily reset the entire chunk: " + pos);
            }
        }
        Rect chunk = Rect.chunk(chunks.get(0));
        var elevated = new Level0PrefabSliceStamp(CORRIDOR, 1, FOOTPRINT.expanded(2), 34, 50);
        var resetElevated = Level0SliceRegen.regions(chunk, null, Level0SliceRegen.owner(chunks.get(0)),
                Map.of(CORRIDOR, elevated), Map.of());
        check(resetElevated.stream().anyMatch(r -> r.rect().equals(elevated.writes().intersection(chunk))
                        && r.lowY() == 30 && r.resetRequired()),
                "Changing an elevated deep prefab must restore the under-floor slab, even with reset=false");

        var beforeWithShaft = new Level0PrefabSlices(SEED, id -> 0, prefab -> true, s -> s.owner().equals(CORRIDOR));
        var shaft = beforeWithShaft.stamps(chunk).get(CORRIDOR);
        check(!before.accepted(CORRIDOR.x(), CORRIDOR.z()).prefab().hole() && shaft.lowY() == 0,
                "The written shaft must be recorded even without the registry hole flag");
        check(Level0SliceRegen.regions(chunk, null, Level0SliceRegen.owner(chunks.get(0)),
                        Map.of(CORRIDOR, shaft), Map.of()).stream()
                .anyMatch(r -> r.lowY() == 0 && r.resetRequired()), "Shaft support must be cleared to Y=0");
        var reverse = new Level0PrefabSlices(SEED, id -> 0, prefab -> true);
        Collections.reverse(chunks);
        for (ChunkPos pos : chunks) {
            check(first.get(pos).equals(reverse.stamps(Rect.chunk(pos)).get(CORRIDOR)),
                    "Slice depended on chunk scan order: " + pos);
        }
        ChunkPos foreign = new ChunkPos(17, 1266);
        Rect foreignChunk = Rect.chunk(foreign);
        before.run(() -> {
            before.protect(foreignChunk, before.intersecting(foreignChunk));
            check(!Level0PrefabSlices.permitsWrite(280, 20267), "Decoration may overwrite a foreign slice");
            before.connectorFor(8, 633);
            check(!Level0PrefabSlices.permitsWrite(280, 20267), "Foreign connector may overwrite the prefab");
            before.connectorFor(9, 633);
            check(Level0PrefabSlices.permitsWrite(280, 20267), "Prefab's own connector cannot reach its footprint");
            check(Level0PrefabSlices.permitsWrite(279, 20267), "Mask leaked outside the footprint");
        });
        check(Level0PrefabSlices.permitsWrite(280, 20267), "Mask leaked outside carving");
        ChunkPos empty = new ChunkPos(-6, -7);
        data.setPrefabSlices(empty.toLong(), Map.of());
        var restored = Level0SaveData.load(data.save(new CompoundTag()));
        for (ChunkPos pos : chunks) {
            check(restored.tracksPrefabSlices(pos.toLong()), "Saved phase-zero slice lost tracking");
            check(first.get(pos).equals(restored.getPrefabSlices(pos.toLong()).get(CORRIDOR)),
                    "Saved phase-zero slice lost its old bounds");
        }
        check(restored.tracksPrefabSlices(empty.toLong()) && restored.getPrefabSlices(empty.toLong()).isEmpty()
                && !restored.tracksPrefabSlices(ChunkPos.asLong(-6, -8)), "Tracked empty and legacy chunks were conflated");
    }

    private static void conflicts() {
        Owner a = new Owner(-9, -633);
        Owner b = new Owner(-8, -633);
        int pa = horizontalPhase(a);
        int pb = horizontalPhase(b);
        var forward = new Level0PrefabSlices(SEED, id -> id.equals(a.id()) ? pa : pb, prefab -> true);
        var reverse = new Level0PrefabSlices(SEED, id -> id.equals(a.id()) ? pa : pb, prefab -> true);
        var winner = forward.accepted(a.x(), a.z());
        check(winner != null && forward.raw(b).writes().intersects(winner.writes())
                && forward.accepted(b.x(), b.z()) == null, "Overlapping equal-area claims did not use the owner tie-break");
        check(reverse.accepted(b.x(), b.z()) == null && winner.equals(reverse.accepted(a.x(), a.z())),
                "Collision resolution depended on owner scan order");
        var missing = new Level0PrefabSlices(SEED, id -> id.equals(a.id()) ? pa : pb, prefab -> false);
        check(missing.raw(a) == null && missing.accepted(a.x(), a.z()) == null, "Missing NBT reserved a footprint");
    }

    private static int horizontalPhase(Owner owner) {
        for (int phase = 0; phase < 10000; phase++) {
            int p = phase;
            var plan = new Level0PrefabSlices(SEED, id -> p, prefab -> true);
            var raw = plan.raw(owner);
            if (raw != null && raw.footprint().x1() - raw.footprint().x0() == 48) return phase;
        }
        throw new AssertionError("No horizontal corridor phase at " + owner);
    }

    private static Map<String, Object> read(String resource) throws IOException {
        try (var stream = Level0PrefabSlicesTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) throw new IOException("Missing " + resource);
            return YamlMini.read(new String(stream.readAllBytes(), StandardCharsets.UTF_8), resource);
        }
    }
}

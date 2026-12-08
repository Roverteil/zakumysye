package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.GenerationTestSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;

public final class Level0PrefabCacheTest {
    public static void main(String[] args) throws Exception {
        GenerationTestSupport.bootstrap();
        CountingTemplate first = new CountingTemplate("minecraft:stone");
        check(blocks(first, false).isEmpty(), "false on cold cache must preserve legacy no-op");
        check(first.reads.get() == 0, "disabled placement must not fill cache");
        var full = blocks(first, true);
        check(full.size() == 2 && full.stream().anyMatch(i -> i.state().isAir()), "cache must include AIR");
        check(full.stream().anyMatch(i -> i.state().is(Blocks.STONE)), "cache must include solids");
        check(blocks(first, false).isEmpty(), "true -> false must not reuse enabled placement");
        check(blocks(first, true) == full && first.reads.get() == 1, "false must not poison/rebuild full cache");

        CountingTemplate second = new CountingTemplate("minecraft:gold_block");
        check(blocks(second, true).stream().anyMatch(i -> i.state().is(Blocks.GOLD_BLOCK)),
                "same resource ID on a replacement template must not reuse old content");
        check(blocks(second, false).isEmpty() && second.reads.get() == 1, "reverse mode order");
        check(blocks(first, true) == full, "template identities must remain isolated");

        var shifted = Level0PrefabPlace.blocksForPlacement(first, Rotation.NONE, 7, true);
        check(shifted.stream().allMatch(i -> i.pos().getY() == 7), "originY belongs in variant key");
        var rotated = Level0PrefabPlace.blocksForPlacement(first, Rotation.CLOCKWISE_90, 31, true);
        check(rotated.stream().anyMatch(i -> i.pos().equals(new BlockPos(11, 31, 0))),
                 "rotation belongs in variant key");
        var shafts = Level0PrefabPlace.floorOpenings(first.getSize(), rotated, 31);
        check(shafts.contains(11, 1) && !shafts.contains(11, 0) && !shafts.contains(0, 0),
                "Only rotated explicit AIR (not solids or missing NBT entries) cuts a shaft");
        check(!Level0PrefabPlace.floorOpenings(first.getSize(), rotated, 30).contains(11, 1),
                "AIR outside the NBT floor must not cut a shaft");
        check(!Level0PrefabPlace.floorOpenings(first.getSize(), blocks(first, false), 31).contains(1, 0),
                "Disabling airPlace must disable shafts");
        check(first.reads.get() == 3, "one read per template, rotation and origin variant");
        try {
            full.add(full.get(0));
            throw new AssertionError("cached block list must be immutable");
        } catch (UnsupportedOperationException expected) {
            // expected
        }

        // In-place edits are explicit: invalidate after the edit, with no active readers.
        first.tag = templateTag("minecraft:diamond_block");
        Level0PrefabPlace.invalidatePrefabCache(first);
        check(blocks(first, true).stream().anyMatch(i -> i.state().is(Blocks.DIAMOND_BLOCK)),
                "explicit invalidation must drop all variants of a mutated template");

        CountingTemplate concurrent = new CountingTemplate("minecraft:stone");
        var pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<List<StructureTemplate.StructureBlockInfo>>> futures = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return blocks(concurrent, true);
                }));
            }
            start.countDown();
            var shared = futures.get(0).get(30, TimeUnit.SECONDS);
            for (var future : futures) {
                check(future.get(30, TimeUnit.SECONDS) == shared, "concurrent cache publication");
            }
            check(concurrent.reads.get() == 1, "concurrent first lookup should decode once");
        } finally {
            pool.shutdownNow();
            check(pool.awaitTermination(30, TimeUnit.SECONDS), "cache test workers did not stop");
        }
        System.out.println("Level0PrefabCacheTest: PASS");
    }

    private static List<StructureTemplate.StructureBlockInfo> blocks(StructureTemplate template, boolean airPlace) {
        return Level0PrefabPlace.blocksForPlacement(template, Rotation.NONE, 31, airPlace);
    }

    private static CompoundTag templateTag(String solidName) {
        CompoundTag tag = new CompoundTag();
        tag.put("size", ints(12, 6, 12));
        ListTag palette = new ListTag();
        for (String name : new String[]{solidName, "minecraft:air"}) {
            CompoundTag state = new CompoundTag();
            state.putString("Name", name);
            palette.add(state);
        }
        tag.put("palette", palette);
        ListTag blocks = new ListTag();
        for (int i = 0; i < 2; i++) {
            CompoundTag block = new CompoundTag();
            block.put("pos", ints(i, 0, 0));
            block.putInt("state", i);
            blocks.add(block);
        }
        tag.put("blocks", blocks);
        return tag;
    }

    private static ListTag ints(int... values) {
        ListTag list = new ListTag();
        for (int value : values) list.add(IntTag.valueOf(value));
        return list;
    }

    private static final class CountingTemplate extends StructureTemplate {
        private volatile CompoundTag tag;
        private final AtomicInteger reads = new AtomicInteger();

        private CountingTemplate(String solidName) {
            tag = templateTag(solidName);
        }

        @Override
        public Vec3i getSize() {
            return new Vec3i(12, 6, 12);
        }

        @Override
        public CompoundTag save(CompoundTag ignored) {
            reads.incrementAndGet();
            return tag.copy();
        }
    }
}

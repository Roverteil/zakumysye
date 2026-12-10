package com.example.backrooms.world.level0;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;

import java.io.File;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.backrooms.world.level0.Level0RegenHelpersTest.check;

/** Mapped 1.20.1 runtime classpath; no server/world/JUnit. Uses only a disposable save file. */
public final class Level0SaveDataTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        anchors();
        snapshots();
        carved();
        fileSaveRace();
        System.out.println("Level0SaveDataTest: PASS");
    }

    private static void anchors() {
        Level0SaveData data = new Level0SaveData();
        check(data.isChunkAnchored(ChunkPos.asLong(0, 0))
                && !data.isChunkCoveredByRealityAnchor(ChunkPos.asLong(0, 0)), "stable spawn is not a real anchor");
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(1600, 31, -1600);
        data.addAnchor(pos, 100);
        check(data.isDirty(), "new anchor dirty");
        check(data.isChunkAnchored(ChunkPos.asLong(102, -98)), "clamped R2");
        check(data.isChunkCoveredByRealityAnchor(ChunkPos.asLong(102, -98))
                && !data.isChunkCoveredByRealityAnchor(ChunkPos.asLong(103, -98)), "bed spawn anchor boundary");
        data.setDirty(false);
        for (int i = 0; i < 100; i++) data.addAnchor(pos, 3);
        check(!data.isDirty() && data.anchorEntries().size() == 1, "duplicate anchor must be a no-op");
        pos.set(0, 0, 0);
        check(data.anchorPositions().get(0).equals(new BlockPos(1600, 31, -1600)), "mutable key retained");
        data.addAnchor(new BlockPos(1600, 31, -1600), 0);
        check(data.isDirty() && !data.isChunkAnchored(ChunkPos.asLong(102, -98)), "radius change rebuilds cache");
        data.setDirty(false);
        data.removeAnchor(new BlockPos(1700, 31, -1600));
        check(!data.isDirty(), "absent removal dirty");
        data.removeAnchor(new BlockPos.MutableBlockPos(1600, 31, -1600));
        check(data.isDirty() && !data.hasAnchors(), "mutable lookup removal");
        check(!data.isChunkCoveredByRealityAnchor(ChunkPos.asLong(100, -100)), "removed anchor must not allow bed spawn");
        data.setDirty(false);
        data.removeAnchor(new BlockPos(1600, 31, -1600));
        check(!data.isDirty(), "duplicate removal dirty");

        BlockPos active = new BlockPos(-1, 32, -1600);
        data.addAnchor(active, 1);
        CompoundTag tag = data.save(new CompoundTag());
        Level0SaveData reloaded = Level0SaveData.load(tag);
        check(reloaded.anchorsIntersecting(-2, -101, -2, -101).contains(active), "active diagonal chunk not restored");
        check(reloaded.anchorsIntersecting(1, -101, 1, -101).isEmpty(), "outside 3x3 coverage");
        tag.getList("Anchors", 10).getCompound(0).remove("Active");
        check(!Level0SaveData.load(tag).hasAnchors(), "legacy placement must not enable an anchor");
    }

    private static void snapshots() throws Exception {
        Level0SaveData data = new Level0SaveData();
        check(data.peekRoom("room") == null, "peek created a room");
        data.bumpRoom("room", 10, RandomSource.create(123));
        var first = data.peekRoom("room");
        check(first.phase == 1 && first.nextEligible >= 210, "first bump/delay");
        check(first != data.peekRoom("room"), "peek must return a copy");
        data.bumpRoom("room", 1000, RandomSource.create(456));
        check(first.phase == 1 && data.peekRoom("room").phase == 2, "snapshot changed after bump");
        check(Modifier.isFinal(Level0SaveData.RoomState.class.getField("phase").getModifiers())
                && Modifier.isFinal(Level0SaveData.RoomState.class.getField("nextEligible").getModifiers()),
                "caller-compatible fields must be final");
        Level0SaveData copy = Level0SaveData.load(data.save(new CompoundTag()));
        check(copy.peekRoom("room").phase == 2
                && copy.peekRoom("room").nextEligible == data.peekRoom("room").nextEligible, "NBT round trip");
    }

    private static void carved() {
        Level0SaveData data = new Level0SaveData();
        data.setCarvedPhase(42, "room", 0);
        check(!data.isDirty(), "phase zero must stay absent");
        data.setCarvedPhase(42, "room", 2);
        data.setDirty(false);
        data.setCarvedPhase(42, "room", 2);
        data.setCarvedPhase(42, "other", 0);
        check(!data.isDirty(), "unchanged/absent carved record dirty");
        check(data.getCarvedPhase(42, "other") == 0, "foreign room polluted");
        data.setCarvedPhase(42, "room", 0);
        check(data.isDirty() && data.save(new CompoundTag()).getList("Carved", 10).isEmpty(), "empty chunk retained");
    }

    private static void fileSaveRace() throws Exception {
        File file = Files.createTempFile("backrooms-regen-save-", ".dat").toFile();
        try {
            BlockingData data = new BlockingData();
            data.setCarvedPhase(7, "room", 1);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread saver = new Thread(() -> {
                try { data.save(file); } catch (Throwable e) { failure.set(e); }
            }, "regen-save-test");
            Thread worker = new Thread(() -> {
                try { data.setCarvedPhase(7, "room", 2); } catch (Throwable e) { failure.set(e); }
            }, "regen-worker-test");
            saver.start();
            check(data.serialized.await(10, TimeUnit.SECONDS), "save did not serialize");
            worker.start();
            // At this point the old NBT exists, but vanilla has not reset dirty.
            // The worker MUST block on the outer save(File) lock, not sneak in.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (worker.isAlive() && worker.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline) {
                Thread.yield();
            }
            boolean blocked = worker.getState() == Thread.State.BLOCKED;
            data.continueSave.countDown();
            saver.join(10000);
            worker.join(10000);
            check(blocked && !saver.isAlive() && !worker.isAlive(), "worker crossed file-save critical section");
            if (failure.get() != null) throw new AssertionError(failure.get());
            check(data.isDirty() && data.getCarvedPhase(7, "room") == 2, "file save lost worker dirty flag");
            check(Level0SaveData.load(NbtIo.readCompressed(file).getCompound("data"))
                    .getCarvedPhase(7, "room") == 1, "first snapshot mismatch");
            data.save(file);
            check(!data.isDirty() && Level0SaveData.load(NbtIo.readCompressed(file).getCompound("data"))
                    .getCarvedPhase(7, "room") == 2, "second save lost mutation");
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private static final class BlockingData extends Level0SaveData {
        final CountDownLatch serialized = new CountDownLatch(1);
        final CountDownLatch continueSave = new CountDownLatch(1);

        @Override
        public CompoundTag save(CompoundTag tag) {
            CompoundTag snapshot = super.save(tag);
            serialized.countDown();
            try {
                if (!continueSave.await(10, TimeUnit.SECONDS)) throw new AssertionError("save barrier timeout");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            return snapshot;
        }
    }
}

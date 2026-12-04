package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.Level0Layout;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import static com.example.backrooms.world.level0.Level0RegenHelpersTest.check;

/** Real SavedData + retry policy/bookkeeping; geometry writes are an explicit adapter, not a fake world. */
public final class Level0CatchupProgressTest {
    public static void main(String[] args) throws Exception {
        Level0SaveData data = new Level0SaveData();
        String room = Level0Layout.roomId(10, 10);
        String foreign = Level0Layout.roomId(11, 10);
        long chunk = ChunkPos.asLong(20, 20);
        data.bumpRoom(room, 0, RandomSource.create(123));
        long nextEligible = data.peekRoom(room).nextEligible;
        check(nextEligible >= 200 && data.getCarvedPhase(chunk, room) == 0, "expected deferred 0 -> global 1");
        data.setCarvedPhase(chunk, foreign, 1);
        var bounds = Level0RegenGeometry.resetBounds(10, 10, 32, 0, null, null).wholeChunks();
        Method frozen = Level0Instability.class.getDeclaredMethod("isWriteSetFrozen",
                Level0SaveData.class, Level0RegenGeometry.Bounds.class);
        frozen.setAccessible(true);
        Level0CatchupQueue<Long> queue = new Level0CatchupQueue<>(4);
        check(Level0CatchupProgress.deferIfStale(data.getCarvedPhase(chunk, room), data.getPhaseOrZero(room),
                () -> queue.add(chunk, 0)), "stale owner allowed a new bump");
        AtomicInteger carves = new AtomicInteger();
        double[] player = {330, 330};
        BlockPos anchor = new BlockPos(340, 31, 340);
        data.addAnchor(anchor, 0);
        java.util.function.Predicate<Long> retry = cl -> Level0CatchupProgress.attempt(
                () -> data.getCarvedPhase(cl, room), () -> data.getPhaseOrZero(room),
                (actualOld, currentNew) -> {
                    check(actualOld == 0 && currentNew == 1, "retry used global old phase instead of actual slice old");
                    try {
                        return !(boolean) frozen.invoke(null, data, bounds)
                                && !Level0RegenPlayerPolicy.blocksCatchup(player[0], player[1], 8, bounds);
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                }, (oldPhase, newPhase) -> {
                    carves.incrementAndGet();
                    Level0RegenBookkeeping.completed(data, 20, 20, 10, 10, oldPhase, newPhase);
                });
        queue.drain(40, 2, retry);
        check(carves.get() == 0 && queue.size() == 1, "protected catch-up advanced bookkeeping");
        player[0] = 1000;
        player[1] = 1000;
        queue.drain(80, 2, retry);
        check(carves.get() == 0 && data.getCarvedPhase(chunk, room) == 0, "move-away bypassed anchor guard");
        data.removeAnchor(anchor);
        player[0] = 330;
        player[1] = 330;
        queue.drain(120, 2, retry);
        check(carves.get() == 0, "player guard ignored without anchor");
        player[0] = 1000;
        player[1] = 1000;
        queue.drain(160, 2, retry);
        check(carves.get() == 1 && queue.size() == 0 && data.getCarvedPhase(chunk, room) == 1,
                "loaded slice stuck at 0 after move-away, without unload");
        check(data.peekRoom(room).phase == 1 && data.peekRoom(room).nextEligible == nextEligible,
                "catch-up bumped phase or changed eligibility");
        check(data.getCarvedPhase(chunk, foreign) == 1, "catch-up marked foreign stale interior current");
        check(!Level0CatchupProgress.deferIfStale(data.getCarvedPhase(chunk, room), data.getPhaseOrZero(room),
                () -> { throw new AssertionError("current owner requeued"); }), "current owner still blocks scheduler");
        data.bumpRoom(room, nextEligible, RandomSource.create(456));
        Level0RegenBookkeeping.completed(data, 20, 20, 10, 10, 1, 2);
        check(data.peekRoom(room).phase == 2 && data.getCarvedPhase(chunk, room) == 2,
                "normal 1 -> 2 bump did not resume after catch-up");

        check(!Level0CatchupProgress.attempt(() -> 0, () -> 1, (oldPhase, newPhase) -> true,
                (oldPhase, newPhase) -> { }), "unconfirmed geometry work was falsely completed");

        // Owner mismatch after a prior partial recarve: queue no phase at all,
        // so a desired phase advancing while queued is resolved on the retry.
        AtomicInteger actual = new AtomicInteger(0);
        AtomicInteger desired = new AtomicInteger(1);
        Level0CatchupQueue<String> mismatch = new Level0CatchupQueue<>(1);
        check(Level0CatchupProgress.deferIfStale(actual.get(), desired.get(), () -> mismatch.add("owner", 0)),
                "mismatched stale owner not queued");
        desired.set(2);
        mismatch.drain(40, 2, key -> Level0CatchupProgress.attempt(actual::get, desired::get,
                (oldPhase, newPhase) -> oldPhase == 0 && newPhase == 2,
                (oldPhase, newPhase) -> actual.set(newPhase)));
        check(actual.get() == 2 && mismatch.size() == 0, "retry retained obsolete global/slice phases");
        AtomicInteger refusedAdmission = new AtomicInteger();
        check(Level0CatchupProgress.deferIfStale(0, 1, refusedAdmission::incrementAndGet)
                && refusedAdmission.get() == 1, "queue admission must never determine bump eligibility");
        System.out.println("Level0CatchupProgressTest: PASS (defer 0 -> 1, move away, catch-up, then bump 1 -> 2)");
    }
}

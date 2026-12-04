package com.example.backrooms.command;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RelightWorkQueueTest {
    public static void main(String[] args) {
        coversInclusiveBoundsOnce();
        sharesBudgetBetweenJobs();
        capsAndDeduplicatesJobs();
        resetsPendingWork();
        boundsMaximumRelightPerTick();
        handlesIntegerEdgesAndInvalidInput();
        retriesFailedVisit();
        System.out.println("RelightWorkQueueTest: OK");
    }

    private static void coversInclusiveBoundsOnce() {
        var queue = new RelightWorkQueue<String>(2);
        check(queue.enqueue("level", -1, 4, -2, 1, 5, 0), "enqueue region");
        check(queue.remainingChecks() == 18, "inclusive volume");
        Set<String> visited = new HashSet<>();
        while (queue.size() > 0) {
            check(queue.drain(5, (key, x, y, z) -> {
                check(key.equals("level"), "job key");
                check(x >= -1 && x <= 1 && y >= 4 && y <= 5 && z >= -2 && z <= 0, "position bounds");
                check(visited.add(x + "/" + y + "/" + z), "no duplicate positions");
            }) <= 5, "per-drain budget");
        }
        check(visited.size() == 18 && queue.remainingChecks() == 0, "complete region");
        check(queue.drain(5, (key, x, y, z) -> fail("empty queue visited")) == 0, "empty drain");
    }

    private static void sharesBudgetBetweenJobs() {
        var queue = new RelightWorkQueue<String>(2);
        queue.enqueue("first", 0, 0, 0, 0, 2, 0);
        queue.enqueue("second", 1, 0, 0, 1, 2, 0);
        List<String> keys = new ArrayList<>();
        check(queue.drain(4, (key, x, y, z) -> keys.add(key)) == 4, "global budget");
        check(keys.equals(List.of("first", "first", "first", "second")), "FIFO across jobs");
        check(queue.remainingChecks() == 2 && queue.size() == 1, "resume second job");
        check(queue.drain(0, (key, x, y, z) -> fail("zero budget visited")) == 0, "zero budget");
    }

    private static void capsAndDeduplicatesJobs() {
        var queue = new RelightWorkQueue<String>(2);
        check(queue.enqueue("a", 0, 0, 0, 0, 1, 0), "first job");
        queue.drain(1, (key, x, y, z) -> { });
        check(!queue.enqueue("a", 0, 0, 0, 0, 1, 0), "deduplicate partially drained job");
        check(queue.enqueue("b", 0, 0, 0, 0, 1, 0), "same coordinates in another dimension");
        check(!queue.enqueue("c", 0, 0, 0, 0, 0, 0), "capacity limit");
        check(queue.remainingChecks() == 3, "rejection leaves counters intact");
        queue.drain(3, (key, x, y, z) -> { });
        check(queue.enqueue("a", 0, 0, 0, 0, 1, 0), "completed region can be queued again");
    }

    private static void resetsPendingWork() {
        var queue = new RelightWorkQueue<String>(1);
        queue.enqueue("old world", 0, 0, 0, 2, 2, 2);
        queue.drain(1, (key, x, y, z) -> { });
        queue.clear();
        check(queue.size() == 0 && queue.remainingChecks() == 0, "reset clears jobs and counter");
        queue.enqueue("new world", 7, 8, 9, 7, 8, 9);
        check(queue.drain(10, (key, x, y, z) -> {
            check(key.equals("new world") && x == 7 && y == 8 && z == 9, "no stale work after reset");
        }) == 1, "new lifecycle work");
    }

    private static void boundsMaximumRelightPerTick() {
        var queue = new RelightWorkQueue<String>(8);
        queue.enqueue("level", -64, 0, -64, 64, 255, 64);
        check(queue.remainingChecks() == 4_260_096L, "radius-4 volume");
        long[] count = {0};
        int ticks = 0;
        while (queue.size() > 0) {
            int done = queue.drain(2048, (key, x, y, z) -> count[0]++);
            check(done > 0 && done <= 2048, "maximum scan budget, including skipped work");
            ticks++;
        }
        check(count[0] == 4_260_096L && ticks == 2081, "all radius-4 work completes incrementally");
    }

    private static void handlesIntegerEdgesAndInvalidInput() {
        var queue = new RelightWorkQueue<String>(1);
        queue.enqueue("edge", Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE,
                Integer.MAX_VALUE, Integer.MIN_VALUE + 1, Integer.MAX_VALUE);
        check(queue.drain(2, (key, x, y, z) -> {
            check(x == Integer.MAX_VALUE && z == Integer.MAX_VALUE, "integer edge coordinates");
            check(y == Integer.MIN_VALUE || y == Integer.MIN_VALUE + 1, "integer edge Y");
        }) == 2, "no cursor overflow at inclusive maximum");
        rejects(() -> new RelightWorkQueue<>(0));
        rejects(() -> queue.drain(-1, (key, x, y, z) -> { }));
        rejects(() -> queue.enqueue("bad", 1, 0, 0, 0, 0, 0));
        rejects(() -> queue.enqueue("huge", Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
        check(queue.remainingChecks() == 0 && queue.size() == 0, "invalid work does not mutate queue");

        var largeQueue = new RelightWorkQueue<String>(3);
        largeQueue.enqueue("large a", Integer.MIN_VALUE, 0, 0, Integer.MAX_VALUE, 0, Integer.MAX_VALUE - 1);
        long remaining = largeQueue.remainingChecks();
        rejects(() -> largeQueue.enqueue("large b", Integer.MIN_VALUE, 0, 0,
                Integer.MAX_VALUE, 0, Integer.MAX_VALUE - 1));
        check(largeQueue.size() == 1 && largeQueue.remainingChecks() == remaining, "total overflow is atomic");
    }

    private static void retriesFailedVisit() {
        var queue = new RelightWorkQueue<String>(1);
        queue.enqueue("retry", 1, 2, 3, 1, 2, 3);
        try {
            queue.drain(1, (key, x, y, z) -> { throw new IllegalStateException("test"); });
            fail("expected visitor failure");
        } catch (IllegalStateException expected) {
            check(queue.remainingChecks() == 1 && queue.size() == 1, "failed visit retains work");
        }
        check(queue.drain(1, (key, x, y, z) -> check(y == 2, "retry same position")) == 1, "retry completes");
    }

    private static void rejects(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        fail("expected IllegalArgumentException");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            fail(message);
        }
    }

    private static void fail(String message) {
        throw new AssertionError(message);
    }
}

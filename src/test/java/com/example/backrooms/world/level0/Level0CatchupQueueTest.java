package com.example.backrooms.world.level0;

import java.util.ArrayList;
import java.util.List;

import static com.example.backrooms.world.level0.Level0RegenHelpersTest.check;

/** Pure JDK test of bounded admission, fair retry deadlines, budgets and unload removal. */
public final class Level0CatchupQueueTest {
    public static void main(String[] args) {
        Level0CatchupQueue<String> queue = new Level0CatchupQueue<>(3);
        check(queue.add("level0:chunk1", 0) && queue.add("icy:chunk1", 0), "dimension-aware admission");
        check(queue.add("level0:chunk2", 0) && !queue.add("overflow", 0), "hard capacity");
        for (int tick = 1; tick < 40; tick++) {
            check(queue.add("level0:chunk1", tick), "duplicate lost at capacity");
            queue.drain(tick, 2, key -> { throw new AssertionError("retry before interval"); });
        }
        List<String> tried = new ArrayList<>();
        queue.drain(40, 2, key -> {
            tried.add(key);
            queue.add(key, 40); // recarve re-enqueue must not create duplicate entries
            return false;
        });
        check(tried.equals(List.of("level0:chunk1", "icy:chunk1")), "deadline reset or budget exceeded");
        queue.drain(41, 2, key -> { throw new AssertionError("global retry pass ran every tick"); });
        queue.drain(60, 2, key -> {
            tried.add(key);
            return true; // unloaded chunk: remove, do not retain a stale level/chunk reference
        });
        check(queue.size() == 2 && tried.get(2).equals("level0:chunk2"), "FIFO starvation / unloaded retained");
        queue.drain(79, 2, key -> { throw new AssertionError("protected retry attempted every tick"); });
        queue.drain(80, 1, key -> true);
        check(queue.size() == 1, "completion/budget");
        queue.drain(81, 1, key -> { throw new AssertionError("budget escaped through another tick"); });
        queue.drain(100, 1, key -> true);
        check(queue.size() == 0, "reserved duplicate reappeared after completion");

        int wrap = Integer.MAX_VALUE - 10;
        queue.add("wrap", wrap);
        queue.drain(wrap + 39, 2, key -> { throw new AssertionError("wrap fired early"); });
        queue.drain(wrap + 40, 2, key -> true);
        check(queue.size() == 0, "int wrap lost retry");
        queue.add("old-server", 0);
        queue.clear();
        queue.drain(100, 2, key -> { throw new AssertionError("stop leaked retry"); });
        check(queue.size() == 0, "stop did not clear dedup state");
        System.out.println("Level0CatchupQueueTest: PASS");
    }
}

package com.example.backrooms.world.level0;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** Server-thread queue: TickTask's tick number is not a delayed-execution deadline. */
final class Level0RelightQueue<T> {
    static final int DELAY_TICKS = 40;
    private record Entry<T>(int scheduledAt, T value) {
    }

    private final ArrayDeque<Entry<T>> pending = new ArrayDeque<>();

    void add(int tick, T value) {
        pending.addLast(new Entry<>(tick, value));
    }

    void drain(int tick, Consumer<T> action) {
        // Subtraction also handles the server's signed int tick-counter wrap.
        while (!pending.isEmpty() && tick - pending.getFirst().scheduledAt() >= DELAY_TICKS) {
            action.accept(pending.removeFirst().value());
        }
    }

    void clear() {
        pending.clear();
    }
}

package com.example.backrooms.world.level0;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Server-thread bounded FIFO, deduplicated without duplicate/tombstone queue entries. */
final class Level0CatchupQueue<K> {
    static final int RETRY_TICKS = 40;
    static final int POLL_TICKS = 20;
    static final int ATTEMPTS_PER_PASS = 2;
    static final int MAX_PENDING = 4096;

    private record Entry<K>(K key, int queuedAt) {
    }

    private final int capacity;
    private final ArrayDeque<Entry<K>> pending = new ArrayDeque<>();
    private final Set<K> keys = new HashSet<>();
    private boolean polled;
    private int lastPoll;

    Level0CatchupQueue() {
        this(MAX_PENDING);
    }

    Level0CatchupQueue(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
    }

    boolean add(K key, int tick) {
        if (keys.contains(key)) return true; // duplicates must not postpone the deadline
        if (keys.size() >= capacity) return false; // scheduler/load can rediscover refused work
        keys.add(key);
        pending.addLast(new Entry<>(key, tick));
        return true;
    }

    void drain(int tick, int budget, Predicate<K> completedOrUnloaded) {
        if (pending.isEmpty() || tick - pending.getFirst().queuedAt() < RETRY_TICKS
                || (polled && tick - lastPoll < POLL_TICKS)) return;
        polled = true;
        lastPoll = tick;
        for (int tried = 0; tried < budget && !pending.isEmpty(); tried++) {
            if (tick - pending.getFirst().queuedAt() < RETRY_TICKS) break;
            Entry<K> entry = pending.removeFirst();
            boolean complete = false;
            try {
                // Keep the key reserved during the callback: recarve can enqueue
                // other mismatched slices, including this key, without duplicates.
                complete = completedOrUnloaded.test(entry.key());
            } finally {
                if (complete) keys.remove(entry.key());
                else pending.addLast(new Entry<>(entry.key(), tick));
            }
        }
    }

    int size() {
        return keys.size();
    }

    void clear() {
        pending.clear();
        keys.clear();
        polled = false;
        lastPoll = 0;
    }
}

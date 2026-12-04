package com.example.backrooms.command;

import java.util.ArrayDeque;
import java.util.Objects;

/** Stores ranges rather than one task per block. Server thread only. */
final class RelightWorkQueue<K> {
    @FunctionalInterface
    interface Visitor<K> {
        void visit(K key, int x, int y, int z);
    }

    private final int capacity;
    private final ArrayDeque<Job<K>> jobs = new ArrayDeque<>();
    private long remainingChecks;

    RelightWorkQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    boolean enqueue(K key, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        Region<K> region = new Region<>(Objects.requireNonNull(key), minX, minY, minZ, maxX, maxY, maxZ);
        long count = region.volume();
        if (jobs.size() >= capacity || jobs.stream().anyMatch(job -> job.region.equals(region))) {
            return false;
        }
        long total;
        try {
            total = Math.addExact(remainingChecks, count);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("queued volume is too large", e);
        }
        jobs.addLast(new Job<>(region, count));
        remainingChecks = total;
        return true;
    }

    int drain(int budget, Visitor<K> visitor) {
        if (budget < 0) {
            throw new IllegalArgumentException("budget must not be negative");
        }
        Objects.requireNonNull(visitor);
        int visited = 0;
        while (visited < budget && !jobs.isEmpty()) {
            Job<K> job = jobs.getFirst();
            Region<K> r = job.region;
            long height = (long) r.maxY - r.minY + 1;
            long depth = (long) r.maxZ - r.minZ + 1;
            int x = (int) (r.minX + job.next / (height * depth));
            int y = (int) (r.minY + job.next % height);
            int z = (int) (r.minZ + job.next / height % depth);
            visitor.visit(r.key, x, y, z);
            job.next++;
            remainingChecks--;
            visited++;
            if (job.next == job.count) {
                jobs.removeFirst();
            }
        }
        return visited;
    }

    long remainingChecks() {
        return remainingChecks;
    }

    int size() {
        return jobs.size();
    }

    void clear() {
        jobs.clear();
        remainingChecks = 0;
    }

    private record Region<K>(K key, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        long volume() {
            if (minX > maxX || minY > maxY || minZ > maxZ) {
                throw new IllegalArgumentException("inverted bounds");
            }
            try {
                return Math.multiplyExact(Math.multiplyExact((long) maxX - minX + 1,
                        (long) maxY - minY + 1), (long) maxZ - minZ + 1);
            } catch (ArithmeticException e) {
                throw new IllegalArgumentException("region is too large", e);
            }
        }
    }

    private static final class Job<K> {
        private final Region<K> region;
        private final long count;
        private long next;

        private Job(Region<K> region, long count) {
            this.region = region;
            this.count = count;
        }
    }
}

package com.example.backrooms.world.level0;

import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.IntSupplier;

/** Shared stale gate/progress policy. No nextEligible: catch-up repairs, it never bumps. */
final class Level0CatchupProgress {
    private Level0CatchupProgress() {
    }

    static boolean deferIfStale(int actual, int desired, Runnable enqueue) {
        if (actual >= desired) return false;
        enqueue.run();
        return true; // still blocks a bump even if a bounded queue refused admission
    }

    static boolean attempt(IntSupplier actual, IntSupplier desired,
                           BiPredicate<Integer, Integer> free, BiConsumer<Integer, Integer> recarve) {
        int oldPhase = actual.getAsInt();
        int newPhase = desired.getAsInt();
        if (oldPhase >= newPhase) return true;
        if (!free.test(oldPhase, newPhase)) return false;
        recarve.accept(oldPhase, newPhase);
        // The recarve's real bookkeeping must confirm completion. Never mark here.
        return actual.getAsInt() >= desired.getAsInt();
    }
}

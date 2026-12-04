package com.example.backrooms.world.level0.seclusion;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Shared by the real repair loop and convergence tests; HashMap bucket order is never dependency order. */
public final class SeclusionTrackingOrder {
    private SeclusionTrackingOrder() { }

    public static <T> List<T> playersFirst(Collection<T> subjects, Predicate<T> isPlayer, ToIntFunction<T> id) {
        return subjects.stream().sorted(Comparator.<T>comparingInt(subject -> isPlayer.test(subject) ? 0 : 1)
                .thenComparingInt(id)).toList();
    }

    /** Only for mandatory-owner spawns such as FishingHook; never gate optional-owner projectiles. */
    public static boolean mandatoryOwnerReady(UUID observer, UUID owner, boolean ownerEmitted) {
        return owner != null && (observer.equals(owner) || ownerEmitted);
    }
}

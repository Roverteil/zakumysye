package com.example.backrooms.world.level0;

import java.util.function.Supplier;

/** Synchronous createLevels publication; adapter keeps the null-event regression world-free. */
final class Level0HandlePublication {
    interface Access<S, L> {
        S server(L level);
        boolean serverThread(S server);
        Iterable<L> levels(S server);
        boolean relevant(L level);
        void publish(L level);
    }

    private Level0HandlePublication() {
    }

    static <S, L> void onLoad(L level, Supplier<S> currentServer, Access<S, L> access) {
        S server = level == null ? currentServer.get() : access.server(level);
        if (server == null) {
            return;
        }
        if (!access.serverThread(server)) {
            // Do not enqueue: publication must finish before prepareLevels starts.
            throw new IllegalStateException("Level0 SavedData publication must run on the server thread");
        }
        if (level != null) {
            if (access.relevant(level)) access.publish(level);
        } else {
            // Forge 47.2.0 extra-dimension Load can carry null (LEVEL_STEM lookup
            // in a DIMENSION-keyed map). The newly inserted levels are available.
            for (L candidate : access.levels(server)) {
                if (access.relevant(candidate)) access.publish(candidate);
            }
        }
    }
}

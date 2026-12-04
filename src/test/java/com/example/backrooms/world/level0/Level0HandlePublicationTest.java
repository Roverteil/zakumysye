package com.example.backrooms.world.level0;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.backrooms.world.level0.Level0RegenHelpersTest.check;

/** Adapter regression for Forge's DIMENSION put / LEVEL_STEM event lookup; no fake game world. */
public final class Level0HandlePublicationTest {
    private record Level(String name, boolean relevant) {
    }

    private static final class Server {
        final Thread thread = Thread.currentThread();
        final Map<String, Level> levels = new LinkedHashMap<>();
        final Map<Level, Object> handles = new ConcurrentHashMap<>();
        final List<String> order = new ArrayList<>();
        int storageCalls;
    }

    public static void main(String[] args) throws Exception {
        Server server = new Server();
        Level0HandlePublication.Access<Server, Level> access = new Level0HandlePublication.Access<>() {
            public Server server(Level level) { return server; }
            public boolean serverThread(Server value) { return Thread.currentThread() == value.thread; }
            public Iterable<Level> levels(Server value) { return value.levels.values(); }
            public boolean relevant(Level level) { return level.relevant(); }
            public void publish(Level level) {
                check(Thread.currentThread() == server.thread, "worker touched storage");
                server.handles.computeIfAbsent(level, key -> {
                    server.storageCalls++;
                    server.order.add("publish:" + level.name());
                    return new Object();
                });
            }
        };
        Level overworld = new Level("overworld", false);
        server.levels.put("DIMENSION:overworld", overworld);
        Level0HandlePublication.onLoad(overworld, () -> server, access);
        Level base = new Level("level0", true);
        server.levels.put("DIMENSION:level0", base);
        check(server.levels.get("LEVEL_STEM:level0") == null, "adapter did not reproduce Forge lookup bug");
        Level0HandlePublication.onLoad(server.levels.get("LEVEL_STEM:level0"), () -> server, access);
        check(server.handles.containsKey(base), "null Load skipped publication of inserted level");
        Level icy = new Level("icy_rooms", true);
        server.levels.put("DIMENSION:icy_rooms", icy);
        Level0HandlePublication.onLoad(null, () -> server, access);
        Level0HandlePublication.onLoad(icy, () -> { throw new AssertionError("direct Load used fallback"); }, access);
        check(server.handles.size() == 2 && server.storageCalls == 2, "irrelevant/duplicate publication");
        server.order.add("prepareLevels");
        check(server.order.equals(List.of("publish:level0", "publish:icy_rooms", "prepareLevels")),
                "publication must finish inside createLevels, before prepareLevels");

        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                check(server.handles.get(base) != null && server.handles.get(icy) != null,
                        "worldgen started without handles");
                try {
                    Level0HandlePublication.onLoad(null, () -> server, access);
                    throw new AssertionError("worker was allowed to publish/storage-get");
                } catch (IllegalStateException expected) { }
            } catch (Throwable error) {
                failure.set(error);
            }
        }, "publication-adapter-worker");
        worker.start();
        worker.join(10000);
        check(!worker.isAlive(), "worker blocked waiting for server");
        if (failure.get() != null) throw new AssertionError(failure.get());
        check(server.storageCalls == 2, "worker or duplicate Load reached storage");
        Level0HandlePublication.<Server, Level>onLoad(null, () -> null, access);
        System.out.println("Level0HandlePublicationTest: PASS (null-event createLevels adapter)");
    }
}

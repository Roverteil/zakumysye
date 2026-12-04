package com.example.backrooms.world.level0;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.server.ServerStoppedEvent;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.backrooms.world.level0.Level0RegenHelpersTest.check;

/** Calls the registered subscribers' real stop handlers; no server/world is launched. */
public final class Level0RegenLifecycleTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        Level0RegenScheduler scheduler = new Level0RegenScheduler();
        Field lastRunField = Level0RegenScheduler.class.getDeclaredField("lastRun");
        lastRunField.setAccessible(true);
        Map<ResourceKey<Level>, Long> lastRun = (Map<ResourceKey<Level>, Long>) lastRunField.get(scheduler);
        lastRun.put(null, 100000L);
        Field bumpsField = Level0RegenScheduler.class.getDeclaredField("RECENT_BUMPS");
        bumpsField.setAccessible(true);
        ((ArrayDeque<String>) bumpsField.get(null)).add("old-world");
        scheduler.onServerStopped(new ServerStoppedEvent(null));
        check(lastRun.isEmpty() && Level0RegenScheduler.recentBumps().isEmpty(), "scheduler kept old world state");
        lastRun.put(null, 0L);
        scheduler.onServerStopped(new ServerStoppedEvent(null));
        check(lastRun.isEmpty(), "second stop must be idempotent");

        Field queueField = Level0Instability.class.getDeclaredField("RELIGHTS");
        queueField.setAccessible(true);
        Level0RelightQueue<Object> queue = (Level0RelightQueue<Object>) queueField.get(null);
        queue.add(100000, new Object());
        new Level0Instability().onServerStopped(new ServerStoppedEvent(null));
        List<Object> ran = new ArrayList<>();
        queue.drain(100040, ran::add);
        check(ran.isEmpty(), "stop kept old relight");

        Field catchupsField = Level0Instability.class.getDeclaredField("CATCHUPS");
        catchupsField.setAccessible(true);
        Level0CatchupQueue<Object> catchups = (Level0CatchupQueue<Object>) catchupsField.get(null);
        catchups.add(new Object(), 100000);
        new Level0Instability().onServerStopped(new ServerStoppedEvent(null));
        check(catchups.size() == 0, "stop kept deferred catch-up/dedup state");

        // The published handle path must not even ask ServerLevel for storage or
        // server-thread status. A bare shell level deliberately has neither.
        // Allocate without running a world constructor; never expose it to game code.
        Object unsafe = unsafe();
        var allocate = unsafe.getClass().getMethod("allocateInstance", Class.class);
        var shell = (net.minecraft.server.level.ServerLevel) allocate.invoke(unsafe,
                net.minecraft.server.level.ServerLevel.class);
        Field handlesField = Level0SaveData.class.getDeclaredField("HANDLES");
        handlesField.setAccessible(true);
        Map<net.minecraft.server.level.ServerLevel, Level0SaveData> handles =
                (Map<net.minecraft.server.level.ServerLevel, Level0SaveData>) handlesField.get(null);
        Level0SaveData published = new Level0SaveData();
        handles.put(shell, published);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                check(Level0SaveData.get(shell) == published, "worker got a different handle");
            } catch (Throwable e) {
                failure.set(e);
            }
        }, "regen-published-handle-test");
        try {
            worker.start();
            worker.join(10000);
            check(!worker.isAlive(), "worker waited on server publication");
            if (failure.get() != null) throw new AssertionError(failure.get());
            new Level0Instability().onServerStopped(new ServerStoppedEvent(null));
            check(!handles.containsKey(shell), "stop retained published handle");
        } finally {
            handles.remove(shell);
        }
        System.out.println("Level0RegenLifecycleTest: PASS (subscriber state; no live server)");
    }

    private static Object unsafe() throws ReflectiveOperationException {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        Field field = type.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return field.get(null);
    }
}

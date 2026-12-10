package com.example.backrooms.client.bbmodel.animation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class BBAnimations {
    private BBAnimations() {}

    public record Vec(float x, float y, float z) {}

    /** Visibility is a step track encoded in the x component: values >= 0.5 show the bone. */
    public enum Channel { POSITION, ROTATION, SCALE, VISIBILITY }

    public enum Loop { LOOP, HOLD, ONCE }

    public enum EventType { SOUND, PARTICLE, INSTRUCTION }

    /** A key's outgoing value, its left-hand limit, and the interpolation toward the next key. */
    public record Key(double tick, Vec value, Vec incoming, String easing) {
        public Key {
            requireDuration(tick);
            value = Objects.requireNonNull(value);
            incoming = incoming == null ? value : incoming;
            easing = easing == null ? "linear" : easing;
        }
    }

    public record Event(double tick, EventType type, String payload) {
        public Event {
            requireDuration(tick);
            Objects.requireNonNull(type);
            Objects.requireNonNull(payload);
        }
    }

    /** Immutable animation data in ticks and radians, with tracks keyed by bone name. */
    public record Clip(String name, double length, Loop loop,
                       Map<String, Map<Channel, List<Key>>> tracks, List<Event> events) {
        public Clip {
            Objects.requireNonNull(name);
            requireDuration(length);
            Objects.requireNonNull(loop);
            Map<String, Map<Channel, List<Key>>> bones = new HashMap<>();
            tracks.forEach((bone, channels) -> {
                EnumMap<Channel, List<Key>> copy = new EnumMap<>(Channel.class);
                channels.forEach((channel, input) -> {
                    if (input.isEmpty()) return;
                    List<Key> keys = new ArrayList<>(input);
                    keys.sort(Comparator.comparingDouble(Key::tick));
                    copy.put(channel, List.copyOf(keys));
                });
                if (!copy.isEmpty()) bones.put(Objects.requireNonNull(bone), Map.copyOf(copy));
            });
            tracks = Map.copyOf(bones);
            List<Event> sorted = new ArrayList<>(events);
            sorted.sort(Comparator.comparingDouble(Event::tick));
            events = List.copyOf(sorted);
        }

        public Vec sample(String bone, Channel channel, double elapsed, Vec fallback) {
            var channels = tracks.get(bone);
            if (channels == null) return fallback;
            var keys = channels.get(channel);
            if (keys == null) return fallback;
            double tick = Math.max(0, elapsed);
            if (loop == Loop.LOOP && length > 0) tick %= length;
            return AnimationSampling.sample(channel, keys, Math.min(tick, length));
        }
    }

    static void requireDuration(double ticks) {
        if (!Double.isFinite(ticks) || ticks < 0) {
            throw new IllegalArgumentException("Expected a finite nonnegative tick duration");
        }
    }

    static void requireTime(double ticks) {
        if (!Double.isFinite(ticks)) {
            throw new IllegalArgumentException("Expected a finite tick time");
        }
    }
}

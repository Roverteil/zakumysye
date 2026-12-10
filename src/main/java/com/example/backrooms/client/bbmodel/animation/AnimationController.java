package com.example.backrooms.client.bbmodel.animation;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Event;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Key;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Loop;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;

public final class AnimationController {
    private static final Channel[] CHANNELS = Channel.values();

    // Weight preserves channels partially faded toward the underlying layer during an interrupted blend.
    private record Contribution(Vec value, double weight) {}

    private Clip clip;
    private double anchorTime;
    private double anchorElapsed;
    private double eventThrough;
    private double transitionStart;
    private double transitionLength;
    private Map<String, Map<Channel, Contribution>> outgoing = Map.of();

    AnimationController() {}

    /** Starts a new playback, including any tick-zero events on the next update. */
    public void play(Clip clip, double now, double transitionTicks) {
        Objects.requireNonNull(clip);
        BBAnimations.requireTime(now);
        BBAnimations.requireDuration(transitionTicks);
        beginTransition(now, transitionTicks);
        this.clip = clip;
        anchorTime = now;
        anchorElapsed = 0;
        eventThrough = Double.NEGATIVE_INFINITY;
    }

    /** Replaces playback without a transition or any events at or before {@code elapsed}. */
    public void seek(Clip clip, double now, double elapsed) {
        Objects.requireNonNull(clip);
        BBAnimations.requireTime(now);
        BBAnimations.requireDuration(elapsed);
        this.clip = clip;
        anchorTime = now;
        anchorElapsed = elapsed;
        eventThrough = elapsed;
        transitionLength = 0;
        outgoing = Map.of();
    }

    /** Releases this controller's channels, optionally fading into the lower layers. */
    public void stop(double now, double transitionTicks) {
        BBAnimations.requireTime(now);
        BBAnimations.requireDuration(transitionTicks);
        beginTransition(now, transitionTicks);
        clip = null;
    }

    public Clip clip() {
        return clip;
    }

    /** Unwrapped time since playback began, usable with {@link #seek} when replacing a clip. */
    public double elapsed(double now) {
        BBAnimations.requireTime(now);
        return clip == null ? 0 : Math.max(0, playbackTime(now));
    }

    /** HOLD finishes at the endpoint without releasing its pose; LOOP does not finish. */
    public boolean finished(double now) {
        BBAnimations.requireTime(now);
        if (clip == null) return outgoing.isEmpty() || transitionMix(now) == 1;
        return clip.loop() != Loop.LOOP && playbackTime(now) >= clip.length();
    }

    private double playbackTime(double now) {
        return anchorElapsed + (now - anchorTime);
    }

    private double sampleTick(double now) {
        if (clip == null) return -1;
        double elapsed = playbackTime(now);
        double length = clip.length();
        if (elapsed < 0 || (clip.loop() == Loop.ONCE && elapsed > length)) return -1;
        if (clip.loop() == Loop.LOOP && length > 0) return loopTick(elapsed, length);
        return Math.min(elapsed, length);
    }

    private static double loopTick(double elapsed, double length) {
        double cycle = Math.floor(elapsed / length);
        if (cycle + 1 == cycle || !Double.isFinite(cycle)) return elapsed % length;
        double boundary = cycle * length;
        if (boundary > elapsed) boundary = (cycle - 1) * length;
        else if ((cycle + 1) * length <= elapsed) boundary = (cycle + 1) * length;
        return Math.min(length, elapsed - boundary);
    }

    private double transitionMix(double now) {
        if (transitionLength == 0) return 1;
        return Math.max(0, Math.min(1, (now - transitionStart) / transitionLength));
    }

    private void beginTransition(double now, double ticks) {
        outgoing = ticks == 0 ? Map.of() : snapshot(now);
        transitionStart = now;
        transitionLength = ticks;
    }

    private Map<String, Map<Channel, Contribution>> snapshot(double now) {
        double tick = sampleTick(now);
        double mix = transitionMix(now);
        Map<String, Map<Channel, List<Key>>> target = tick < 0 ? Map.of() : clip.tracks();
        Map<String, Map<Channel, Contribution>> result = new HashMap<>();
        if (mix < 1) {
            outgoing.forEach((bone, values) -> capture(result, bone, values, target.get(bone), tick, mix));
        }
        if (mix > 0) {
            target.forEach((bone, tracks) -> {
                if (!result.containsKey(bone)) capture(result, bone, null, tracks, tick, mix);
            });
        }
        return result;
    }

    private static void capture(Map<String, Map<Channel, Contribution>> result, String bone,
                                Map<Channel, Contribution> source, Map<Channel, List<Key>> tracks,
                                double tick, double mix) {
        EnumMap<Channel, Contribution> channels = new EnumMap<>(Channel.class);
        for (Channel channel : CHANNELS) {
            Contribution from = source == null ? null : source.get(channel);
            List<Key> keys = tracks == null ? null : tracks.get(channel);
            double sourceWeight = from == null ? 0 : from.weight() * (1 - mix);
            double targetWeight = keys == null ? 0 : mix;
            double weight = sourceWeight + targetWeight;
            if (weight > 0) {
                channels.put(channel, new Contribution(blend(channel, from, keys, tick, sourceWeight, targetWeight), weight));
            }
        }
        if (!channels.isEmpty()) result.put(bone, channels);
    }

    void apply(String bone, BBAnimator.Pose pose, double now) {
        double mix = transitionMix(now);
        double tick = sampleTick(now);
        Map<Channel, Contribution> source = mix < 1 ? outgoing.get(bone) : null;
        Map<Channel, List<Key>> tracks = tick >= 0 && mix > 0 ? clip.tracks().get(bone) : null;
        if (source == null && tracks == null) return;
        for (Channel channel : CHANNELS) {
            Contribution from = source == null ? null : source.get(channel);
            List<Key> keys = tracks == null ? null : tracks.get(channel);
            double sourceWeight = from == null ? 0 : from.weight() * (1 - mix);
            double targetWeight = keys == null ? 0 : mix;
            double weight = sourceWeight + targetWeight;
            if (weight > 0) {
                pose.apply(channel, blend(channel, from, keys, tick, sourceWeight, targetWeight), weight);
            }
        }
    }

    private static Vec blend(Channel channel, Contribution from, List<Key> keys, double tick,
                             double sourceWeight, double targetWeight) {
        if (targetWeight == 0) return from.value();
        Vec value = AnimationSampling.sample(channel, keys, tick);
        if (sourceWeight == 0) return value;
        return AnimationSampling.lerp(from.value(), value, targetWeight / (sourceWeight + targetWeight));
    }

    EventWindow advance(double now, boolean dispatch) {
        if (transitionLength > 0 && transitionMix(now) == 1) {
            outgoing = Map.of();
            transitionLength = 0;
        }
        if (clip == null) return null;
        double to = playbackTime(now);
        double from = eventThrough;
        if (to < 0 || to <= from) return null;
        eventThrough = to;
        if (!dispatch || clip.events().isEmpty() || clip.events().get(0).tick() > clip.length()) return null;
        if (clip.loop() != Loop.LOOP && from >= clip.length()) return null;
        return new EventWindow(clip, from, to);
    }

    record EventWindow(Clip clip, double from, double to) {
        void dispatch(Consumer<Event> sink) {
            double length = clip.length();
            if (clip.loop() != Loop.LOOP || length == 0) {
                forward(Math.min(to, length), 0, 0, sink);
                return;
            }
            // Check the preceding cycle for a rounded quotient at an exact end/start boundary.
            double cycle = Math.max(0, Math.floor(from / length) - 1);
            while (cycle * length <= to) {
                forward(to, cycle, length, sink);
                double next = cycle + 1;
                if (next == cycle) break;
                cycle = next;
            }
        }

        private void forward(double end, double cycle, double period, Consumer<Event> sink) {
            for (Event event : clip.events()) {
                if (event.tick() > clip.length()) break;
                double tick = Math.fma(cycle, period, event.tick());
                if (tick > end) break;
                if (tick > from) sink.accept(event);
            }
        }
    }
}

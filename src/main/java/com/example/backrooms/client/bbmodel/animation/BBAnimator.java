package com.example.backrooms.client.bbmodel.animation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Event;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;

/** Frame-local animation state for one rendered instance. */
public final class BBAnimator {
    private final Map<String, AnimationController> controllers = new LinkedHashMap<>();
    private final Pose pose = new Pose();
    private double now;

    @FunctionalInterface
    public interface BoneOverride {
        void apply(String bone, Pose pose);
    }

    /** The same mutable pose is reused by each {@link BBAnimator#pose} call. */
    public static final class Pose {
        private static final Vec ZERO = new Vec(0, 0, 0);
        private static final Vec ONE = new Vec(1, 1, 1);
        private Vec position = ZERO;
        private Vec rotation = ZERO;
        private Vec scale = ONE;
        private boolean visible = true;

        private void reset() {
            position = ZERO;
            rotation = ZERO;
            scale = ONE;
            visible = true;
        }

        public Vec position() { return position; }
        public Vec rotation() { return rotation; }
        public Vec scale() { return scale; }
        public boolean visible() { return visible; }

        public void position(Vec value) { position = Objects.requireNonNull(value); }
        public void rotation(Vec value) { rotation = Objects.requireNonNull(value); }
        public void scale(Vec value) { scale = Objects.requireNonNull(value); }
        public void visible(boolean value) { visible = value; }

        void apply(Channel channel, Vec value, double weight) {
            switch (channel) {
                case POSITION -> position = AnimationSampling.lerp(position, value, weight);
                case ROTATION -> rotation = AnimationSampling.lerp(rotation, value, weight);
                case SCALE -> scale = AnimationSampling.lerp(scale, value, weight);
                case VISIBILITY -> visible = AnimationSampling.lerp(visible ? 1 : 0, value.x(), weight) >= 0.5;
            }
        }
    }

    private record Dispatch(String controller, AnimationController.EventWindow window) {}

    public AnimationController controller(String name) {
        return controllers.computeIfAbsent(Objects.requireNonNull(name), ignored -> new AnimationController());
    }

    /** Sets the pose sampling time. A null listener consumes events without dispatching them. */
    public void update(double now, BiConsumer<String, Event> events) {
        BBAnimations.requireTime(now);
        this.now = now;
        ArrayList<Dispatch> pending = null;
        for (var entry : controllers.entrySet()) {
            var window = entry.getValue().advance(now, events != null);
            if (window != null) {
                if (pending == null) pending = new ArrayList<>();
                pending.add(new Dispatch(entry.getKey(), window));
            }
        }
        if (pending != null) {
            for (Dispatch next : pending) {
                next.window().dispatch(event -> events.accept(next.controller(), event));
            }
        }
    }

    public Pose pose(String bone) {
        pose.reset();
        for (AnimationController controller : controllers.values()) controller.apply(bone, pose, now);
        return pose;
    }

    public Pose pose(String bone, BoneOverride override) {
        Pose result = pose(bone);
        if (override != null) override.apply(bone, result);
        return result;
    }
}

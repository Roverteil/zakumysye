package com.example.backrooms.client.bbmodel.animation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Event;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.EventType;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Key;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Loop;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;

public final class BBAnimationRegression {
    private static final String BONE = "root";

    public static void main(String[] args) {
        interpolation();
        loopModes();
        layersAndOverride();
        transitionSnapshot();
        overlayFadesAgainstLiveLowerLayers();
        eventCrossings();
        eventReloadAndCallback();
    }

    private static void interpolation() {
        BBAnimator animator = new BBAnimator();
        AnimationController layer = animator.controller("main");
        List<Key> position = new ArrayList<>(List.of(key(10, 30, 20, "step"), key(2, 4, 2, "linear"),
                key(20, 40, 35, "linear")));
        Map<Channel, List<Key>> tracks = new HashMap<>(Map.of(
                Channel.POSITION, position,
                Channel.ROTATION, List.of(key(0, 0, "linear"), key(4, 4, "catmullrom"),
                        key(8, 8, "linear"), key(12, 0, "linear")),
                Channel.SCALE, List.of(key(0, 1, "easeOutBack"), key(8, 2, "linear")),
                Channel.VISIBILITY, List.of(key(0, 1, "linear"), key(5, 0, "linear"))));
        layer.play(clip(20, Loop.HOLD, tracks, List.of()), 3, 0);
        position.clear();
        tracks.clear();

        assert close(pose(animator, 3).position().x(), 2);
        assert close(pose(animator, 5).position().x(), 4);
        assert close(pose(animator, 9).position().x(), 12);
        assert close(pose(animator, 13).position().x(), 30);
        assert close(pose(animator, 22.9).position().x(), 30);
        assert close(pose(animator, 23).position().x(), 40);
        assert close(pose(animator, 9).rotation().x(), 6.75);
        assert pose(animator, 7).scale().x() > 2;
        assert pose(animator, 7).visible();
        assert !pose(animator, 8).visible();
    }

    private static void loopModes() {
        BBAnimator animator = new BBAnimator();
        AnimationController layer = animator.controller("main");
        var track = Map.of(Channel.POSITION, List.of(key(0, 2, "linear"), key(4, 10, "linear")));
        layer.play(clip(4, Loop.ONCE, track, List.of()), 0, 0);
        assert !layer.finished(3.9);
        assert layer.finished(4);
        assert close(pose(animator, 4).position().x(), 10);
        assert close(pose(animator, 4.1).position().x(), 0);
        layer.play(clip(4, Loop.HOLD, track, List.of()), 5, 0);
        assert layer.finished(19);
        assert close(pose(animator, 19).position().x(), 10);
        layer.play(clip(4, Loop.LOOP, track, List.of()), 20, 0);
        assert !layer.finished(30);
        assert close(pose(animator, 26).position().x(), 6);
        assert close(pose(animator, 28).position().x(), 2);

        var fractional = Map.of(Channel.POSITION, List.of(key(0, 2, "linear"), key(0.1, 10, "linear")));
        layer.play(clip(0.1, Loop.LOOP, fractional, List.of()), 0, 0);
        assert close(pose(animator, Math.nextDown(0.5)).position().x(), 10);
        assert close(pose(animator, 0.5).position().x(), 2);
    }

    private static void layersAndOverride() {
        BBAnimator animator = new BBAnimator();
        AnimationController base = animator.controller("base");
        AnimationController overlay = animator.controller("overlay");
        assert overlay == animator.controller("overlay");
        overlay.play(clip(5, Loop.HOLD, Map.of(
                Channel.ROTATION, List.of(key(0, 3, "linear")),
                Channel.SCALE, List.of()), List.of()), 0, 0);
        base.play(clip(5, Loop.HOLD, Map.of(
                Channel.POSITION, List.of(key(0, 1, "linear")),
                Channel.ROTATION, List.of(key(0, 2, "linear")),
                Channel.SCALE, List.of(key(0, 4, "linear"))), List.of()), 0, 0);
        BBAnimator.Pose result = pose(animator, 1);
        assert close(result.position().x(), 1);
        assert close(result.rotation().x(), 3);
        assert close(result.scale().x(), 4);
        assert result.visible();
        BBAnimator.Pose overridden = animator.pose(BONE, (bone, pose) -> {
            assert bone.equals(BONE);
            assert close(pose.rotation().x(), 3);
            pose.rotation(v(5));
            pose.visible(false);
        });
        assert result == overridden;
        assert close(overridden.rotation().x(), 5);
        assert !overridden.visible();
        BBAnimator.Pose reset = animator.pose("other");
        assert reset == overridden;
        assert reset.position().equals(v(0));
        assert reset.rotation().equals(v(0));
        assert reset.scale().equals(v(1));
        assert reset.visible();
    }

    private static void transitionSnapshot() {
        BBAnimator animator = new BBAnimator();
        AnimationController base = animator.controller("base");
        AnimationController layer = animator.controller("layer");
        base.play(clip(100, Loop.HOLD, Map.of(
                Channel.POSITION, List.of(key(0, 10, "linear"), key(100, 110, "linear")),
                Channel.SCALE, List.of(key(0, 2, "linear"))), List.of()), 0, 0);
        layer.play(clip(100, Loop.HOLD, Map.of(
                Channel.POSITION, List.of(key(0, 20, "linear"), key(100, 120, "linear")),
                Channel.VISIBILITY, List.of(key(0, 0, "linear"))), List.of()), 0, 0);
        layer.play(clip(100, Loop.HOLD, Map.of(
                Channel.POSITION, List.of(key(0, 44, "linear"), key(100, 144, "linear")),
                Channel.SCALE, List.of(key(0, 4, "linear"))), List.of()), 4, 4);
        assert close(pose(animator, 4).position().x(), 24);
        assert !pose(animator, 4).visible();
        assert close(pose(animator, 6).position().x(), 35);
        assert close(pose(animator, 6).scale().x(), 3);
        assert pose(animator, 6).visible();
        layer.stop(6, 4);
        assert close(pose(animator, 6).position().x(), 35);
        assert close(pose(animator, 6).scale().x(), 3);
        assert close(pose(animator, 8).position().x(), 26.5);
        assert close(pose(animator, 8).scale().x(), 2.5);
        assert !layer.finished(8);
        assert layer.finished(10);
        assert close(pose(animator, 10).position().x(), 20);
        assert close(pose(animator, 10).scale().x(), 2);
        assert pose(animator, 10).visible();
    }

    private static void overlayFadesAgainstLiveLowerLayers() {
        BBAnimator animator = new BBAnimator();
        AnimationController mechanism = animator.controller("mechanism");
        AnimationController idle = animator.controller("idle");
        AnimationController diagnostic = animator.controller("diagnostic");
        mechanism.play(clip(10, Loop.HOLD, Map.of(
                Channel.ROTATION, List.of(key(0, 0, "linear"), key(10, 10, "linear"))), List.of()), 0, 0);
        idle.play(clip(10, Loop.HOLD, Map.of(
                Channel.POSITION, List.of(key(0, 2, "linear"), key(10, 12, "linear"))), List.of()), 0, 0);
        diagnostic.play(clip(10, Loop.HOLD, Map.of(
                Channel.ROTATION, List.of(key(0, 9, "linear")),
                Channel.POSITION, List.of(key(0, 11, "linear"))), List.of()), 1, 4);
        assert close(pose(animator, 1).rotation().x(), 1);
        assert close(pose(animator, 3).rotation().x(), 6);
        assert close(pose(animator, 3).position().x(), 8);

        diagnostic.stop(3, 4);
        assert close(pose(animator, 3).rotation().x(), 6);
        assert close(pose(animator, 5).rotation().x(), 6);
        assert close(pose(animator, 5).position().x(), 8);
        assert close(pose(animator, 7).rotation().x(), 7);
        assert close(pose(animator, 7).position().x(), 9);
    }

    private static void eventCrossings() {
        BBAnimator animator = new BBAnimator();
        AnimationController layer = animator.controller("main");
        List<String> events = new ArrayList<>();
        BiConsumer<String, Event> listener = (controller, event) ->
                events.add(controller + ":" + event.type() + ":" + event.payload());
        Clip loop = clip(4, Loop.LOOP, Map.of(), List.of(
                new Event(4, EventType.INSTRUCTION, "end"),
                new Event(1, EventType.PARTICLE, "p"),
                new Event(0, EventType.SOUND, "start"),
                new Event(1, EventType.PARTICLE, "p2")));
        layer.play(loop, 1, 0);
        animator.update(0, listener);
        animator.update(1, listener);
        animator.update(1, listener);
        animator.update(2, listener);
        animator.update(1.5, listener);
        animator.update(2, listener);
        animator.update(9, listener);
        assert events.equals(List.of(
                "main:SOUND:start", "main:PARTICLE:p", "main:PARTICLE:p2", "main:INSTRUCTION:end",
                "main:SOUND:start", "main:PARTICLE:p", "main:PARTICLE:p2", "main:INSTRUCTION:end",
                "main:SOUND:start")) : events;

        events.clear();
        layer.play(clip(0, Loop.LOOP, Map.of(), List.of(new Event(0, EventType.SOUND, "zero"))), 10, 0);
        animator.update(10, listener);
        animator.update(100, listener);
        assert events.equals(List.of("main:SOUND:zero")) : events;
        events.clear();
        layer.play(clip(0.1, Loop.LOOP, Map.of(), List.of(new Event(0, EventType.SOUND, "start"),
                new Event(0.1, EventType.INSTRUCTION, "end"))), 0, 0);
        layer.seek(layer.clip(), 0, 0.4);
        animator.update(Math.nextDown(0.5) - 0.4, listener);
        assert events.isEmpty() : events;
        animator.update(0.5 - 0.4, listener);
        animator.update(0.5 - 0.4, listener);
        assert events.equals(List.of("main:INSTRUCTION:end", "main:SOUND:start")) : events;
    }

    private static void eventReloadAndCallback() {
        BBAnimator animator = new BBAnimator();
        AnimationController layer = animator.controller("main");
        Clip old = clip(4, Loop.ONCE, Map.of(), List.of(new Event(0, EventType.SOUND, "old")));
        Clip replacement = clip(4, Loop.ONCE, Map.of(), List.of(
                new Event(0, EventType.SOUND, "new"),
                new Event(1, EventType.SOUND, "seek point"),
                new Event(2, EventType.SOUND, "pending"),
                new Event(4, EventType.SOUND, "end")));
        layer.play(old, 99, 0);
        animator.update(100, null);
        layer.seek(replacement, 100, layer.elapsed(100));
        List<String> events = new ArrayList<>();
        BiConsumer<String, Event> listener = (controller, event) -> {
            events.add(controller + ":" + event.payload());
            animator.controller("new layer");
        };
        assert layer.clip() == replacement;
        animator.update(100, listener);
        animator.update(101, listener);
        animator.update(200, listener);
        animator.update(200, listener);
        assert events.equals(List.of("main:pending", "main:end")) : events;
    }

    private static Clip clip(double length, Loop loop, Map<Channel, List<Key>> tracks, List<Event> events) {
        return new Clip("test", length, loop, Map.of(BONE, tracks), events);
    }

    private static BBAnimator.Pose pose(BBAnimator animator, double now) {
        animator.update(now, null);
        return animator.pose(BONE);
    }

    private static Key key(double tick, float value, String easing) {
        return key(tick, value, value, easing);
    }

    private static Key key(double tick, float value, float incoming, String easing) {
        return new Key(tick, v(value), v(incoming), easing);
    }

    private static Vec v(float value) {
        return new Vec(value, value, value);
    }

    private static boolean close(float actual, double expected) {
        return Math.abs(actual - expected) < 1E-5;
    }
}

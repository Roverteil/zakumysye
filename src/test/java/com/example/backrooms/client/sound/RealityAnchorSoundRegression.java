package com.example.backrooms.client.sound;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Event;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.EventType;
import com.example.backrooms.client.bbmodel.model.BBModelParser;

import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.NO_ANIMATION;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class RealityAnchorSoundRegression {
    private static final String PREFIX = "backrooms:reality_anchor.";

    public static void main(String[] args) throws Exception {
        var stream = RealityAnchorSoundRegression.class.getResourceAsStream("/assets/backrooms/bbmodels/reality_anchor.bbmodel");
        assert stream != null;
        try (var reader = new InputStreamReader(stream, UTF_8)) {
            var clips = BBModelParser.parse(reader).clips();
            marker(clips.get("deploy"), "switch_on", 5);
            marker(clips.get("retract"), "switch_off", 1);
            testClicks(clips.get("controls_test"));
        }
    }

    private static void marker(Clip clip, String sound, int markerTick) {
        var events = clip.events().stream().filter(e -> e.type() == EventType.SOUND).toList();
        assert events.size() == 1;
        Event cue = events.get(0);
        assert cue.payload().equals(PREFIX + sound);
        assert Math.ceil(cue.tick()) == markerTick;
        assert cue.tick() <= clip.length();
        assertHalfway(clip, cue, 1, sound.equals("switch_on"));

        var heard = new ArrayList<Event>();
        var track = new AnchorSoundTrack();
        track.update(clip, NO_ANIMATION, 99, heard::add);
        track.update(clip, 100, 100 + markerTick - 1, heard::add);
        assert heard.isEmpty();
        track.update(clip, 100, 100 + markerTick, heard::add);
        track.update(clip, 100, 100 + markerTick, heard::add);
        track.update(clip, 100, 140, heard::add);
        assert heard.equals(List.of(cue)) : "A timeline cue must play exactly once";
        track.update(clip, 200, 201 + markerTick, heard::add);
        assert heard.equals(List.of(cue, cue)) : "A new play may catch up to a slightly late cue";
        track.update(clip, 300, 309 + markerTick, heard::add);
        assert heard.size() == 2 : "Stale cues must not play";

        var joined = new AnchorSoundTrack();
        joined.update(clip, 400, 400 + markerTick, heard::add);
        joined.update(clip, 400, 401 + markerTick, heard::add);
        assert heard.size() == 2 : "A new observer must not replay cues that have already passed";
    }

    private static void testClicks(Clip clip) {
        var events = clip.events().stream().filter(e -> e.type() == EventType.SOUND).toList();
        assert events.stream().map(Event::payload).toList().equals(List.of(
                PREFIX + "test_switch_1.down", PREFIX + "controls_test", PREFIX + "test_switch_2.down",
                PREFIX + "test_switch_3.down", PREFIX + "test_switch_1.up", PREFIX + "test_switch_2.up",
                PREFIX + "test_switch_3.up"));
        assert events.get(1).tick() == 6;

        for (int lever = 1; lever <= 3; lever++) {
            Event down = events.get(lever == 1 ? 0 : lever);
            Event up = events.get(lever + 3);
            assertHalfway(clip, down, lever, false);
            assertHalfway(clip, up, lever, true);
            int control = lever - 1;
            assert RealityAnchorAudio.testCue(down.payload(), i -> i == control).equals(PREFIX + "switch_off");
            assert RealityAnchorAudio.testCue(up.payload(), i -> i == control).equals(PREFIX + "switch_on");
            assert RealityAnchorAudio.testCue(down.payload(), i -> i != control).equals(PREFIX + "switch_on");
            assert RealityAnchorAudio.testCue(up.payload(), i -> i != control).equals(PREFIX + "switch_off");
        }
        assert RealityAnchorAudio.testCue(events.get(1).payload(), i -> true).equals(PREFIX + "controls_test");

        var heard = new ArrayList<Event>();
        var track = new AnchorSoundTrack();
        track.update(clip, NO_ANIMATION, 99, heard::add);
        for (long now = 100; now <= 150; now++) track.update(clip, 100, now, heard::add);
        assert heard.equals(events) : "All test cues must play in order, exactly once";
    }

    private static void assertHalfway(Clip clip, Event cue, int lever, boolean rising) {
        String bone = "switch_" + lever;
        double half = Math.toRadians(39) / 2;
        float at = clip.sample(bone, Channel.ROTATION, cue.tick(), null).x();
        float before = clip.sample(bone, Channel.ROTATION, cue.tick() - 0.1, null).x();
        float after = clip.sample(bone, Channel.ROTATION, cue.tick() + 0.1, null).x();
        assert Math.abs(at - half) < 0.001 : "Click must coincide with the lever crossing the midpoint";
        assert rising ? before < half && after > half : before > half && after < half;
    }
}

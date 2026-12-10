package com.example.backrooms.client.sound;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Event;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.EventType;

import java.util.function.Consumer;

final class AnchorSoundTrack {
    private static final int MAX_LATE_TICKS = 8;
    private boolean initialized;
    private String name;
    private long start;
    private double through;

    void update(Clip clip, long start, long now, Consumer<Event> play) {
        if (clip == null) return;
        double elapsed = start == Long.MIN_VALUE ? Double.POSITIVE_INFINITY : (double) now - start;
        if (!initialized || this.start != start || !clip.name().equals(name)) {
            // Chunk data can contain an animation that began before this client arrived.
            through = initialized ? Double.NEGATIVE_INFINITY : elapsed;
            name = clip.name();
            this.start = start;
            initialized = true;
        }
        if (elapsed <= through) return;
        if (elapsed <= clip.length() + MAX_LATE_TICKS) {
            for (Event event : clip.events()) {
                if (event.tick() > elapsed) break;
                if (event.type() == EventType.SOUND && event.tick() > through
                        && elapsed - event.tick() <= MAX_LATE_TICKS) play.accept(event);
            }
        }
        through = elapsed;
    }
}

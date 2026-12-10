package com.example.backrooms.client.sound;

import com.example.backrooms.Sounds;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.client.bbmodel.RealityAnchorVisuals;
import com.example.backrooms.client.bbmodel.render.BBModelResources;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.IntPredicate;

import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.ANCHOR;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.CONTROLS_TEST;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.DEPLOY;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.LOCK;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.RETRACT;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.STABILIZE;

public final class RealityAnchorAudio {
    private static final double RANGE_SQUARED = 16 * 16;
    private static final String SOUND_PREFIX = "backrooms:reality_anchor.";
    private static final Map<RealityAnchorBlockEntity, Playback> PLAYBACK = new WeakHashMap<>();

    private RealityAnchorAudio() {}

    public static void tick(Level level, BlockPos pos, BlockState blockState, RealityAnchorBlockEntity anchor) {
        Minecraft client = Minecraft.getInstance();
        Playback playback = PLAYBACK.computeIfAbsent(anchor, ignored -> new Playback());
        long now = level.getGameTime();
        boolean on = anchor.isOn(ANCHOR);
        var loaded = BBModelResources.get(RealityAnchorVisuals.MODEL);
        if (loaded != null) {
            var clips = loaded.model().clips();
            playback.motion.update(clips.get(on ? DEPLOY : RETRACT), anchor.motionStart(), now,
                    event -> playMarker(anchor, event.payload()));
            playback.test.update(clips.get(CONTROLS_TEST), anchor.controlsStart(), now,
                    event -> playMarker(anchor, testCue(event.payload(), anchor::isOn)));
        }

        var manager = client.getSoundManager();
        boolean shouldLoop = on && inRange(client, pos);
        if (!shouldLoop) {
            if (playback.loop != null) {
                manager.stop(playback.loop);
                playback.loop = null;
            }
            playback.retryAt = now;
        } else if (now >= playback.retryAt && (playback.loop == null || !manager.isActive(playback.loop))) {
            playback.loop = new AnchorSound(anchor, Sounds.ANCHOR_OPERATING_LOOP.get(), true);
            manager.play(playback.loop);
            playback.retryAt = now + 20;
        }
    }

    static String testCue(String effect, IntPredicate isOn) {
        // The self-test flips each lever relative to its live position, then restores it.
        return switch (effect) {
            case SOUND_PREFIX + "test_switch_1.down" -> click(!isOn.test(ANCHOR));
            case SOUND_PREFIX + "test_switch_1.up" -> click(isOn.test(ANCHOR));
            case SOUND_PREFIX + "test_switch_2.down" -> click(!isOn.test(LOCK));
            case SOUND_PREFIX + "test_switch_2.up" -> click(isOn.test(LOCK));
            case SOUND_PREFIX + "test_switch_3.down" -> click(!isOn.test(STABILIZE));
            case SOUND_PREFIX + "test_switch_3.up" -> click(isOn.test(STABILIZE));
            default -> effect;
        };
    }

    private static String click(boolean up) {
        return SOUND_PREFIX + (up ? "switch_on" : "switch_off");
    }

    private static void playMarker(RealityAnchorBlockEntity anchor, String payload) {
        ResourceLocation id = ResourceLocation.tryParse(payload);
        if (id == null) return;
        SoundEvent sound = ForgeRegistries.SOUND_EVENTS.getValue(id);
        if (sound != null) playCue(anchor, sound);
    }

    public static void playCue(RealityAnchorBlockEntity anchor, SoundEvent sound) {
        Minecraft client = Minecraft.getInstance();
        if (inRange(client, anchor.getBlockPos())) {
            client.getSoundManager().play(new AnchorSound(anchor, sound, false));
        }
    }

    private static boolean inRange(Minecraft client, BlockPos pos) {
        return client.gameRenderer.getMainCamera().isInitialized()
                && client.gameRenderer.getMainCamera().getPosition().distanceToSqr(Vec3.atCenterOf(pos)) < RANGE_SQUARED;
    }

    private static final class Playback {
        private final AnchorSoundTrack motion = new AnchorSoundTrack();
        private final AnchorSoundTrack test = new AnchorSoundTrack();
        private AnchorSound loop;
        private long retryAt = Long.MIN_VALUE;
    }

    private static final class AnchorSound extends AbstractTickableSoundInstance {
        private final WeakReference<RealityAnchorBlockEntity> owner;

        private AnchorSound(RealityAnchorBlockEntity anchor, SoundEvent sound, boolean loop) {
            super(sound, SoundSource.BLOCKS, RandomSource.create());
            owner = new WeakReference<>(anchor);
            Vec3 center = Vec3.atCenterOf(anchor.getBlockPos());
            x = center.x;
            y = center.y;
            z = center.z;
            looping = loop;
            volume = loop ? 0.3F : 1F;
        }

        @Override
        public boolean canPlaySound() {
            RealityAnchorBlockEntity anchor = owner.get();
            return anchor != null && !anchor.isRemoved() && anchor.getLevel() == Minecraft.getInstance().level
                    && (!looping || anchor.isOn(ANCHOR));
        }

        @Override
        public void tick() {
            if (!canPlaySound()) stop();
        }
    }
}

package com.example.backrooms.client.bbmodel;

import com.example.backrooms.Backrooms;
import com.example.backrooms.block.entity.ModBlockEntities;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.render.BBBlockEntityRenderer;
import com.example.backrooms.client.bbmodel.render.BBModelResources;
import com.example.backrooms.client.bbmodel.render.BBRenderLayer;
import com.example.backrooms.client.bbmodel.render.EmissiveLayer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.*;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RealityAnchorVisuals {
    public static final ResourceLocation MODEL = new ResourceLocation(Backrooms.MOD_ID, "bbmodels/reality_anchor.bbmodel");
    public static final float NEEDLE_REST_ANGLE = 33F;
    private static final float LEFT = -58F;
    private static final float RIGHT = 58F;
    private static final int NEEDLE_RETURN_TICKS = 8;
    private static final float SWITCH_ON = (float) Math.toRadians(39);
    private static final String NEEDLE = "gauge_needle";
    private static final String IDLE = "idle_powered";
    private static final String[] SWITCH_BONES = {"switch_1", "switch_2", "switch_3"};
    private static final Vec ZERO = new Vec(0, 0, 0);
    private static final Controls OFF = new Controls(LEFT, 0, 0, 0);

    private RealityAnchorVisuals() {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.REALITY_ANCHOR.get(), context -> {
            Map<RealityAnchorBlockEntity, ModelPose> states = new WeakHashMap<>();
            return new BBBlockEntityRenderer<>(MODEL,
                    anchor -> {
                        var loaded = BBModelResources.get(MODEL);
                        var pose = states.computeIfAbsent(anchor, ignored -> new ModelPose());
                        if (loaded != null && anchor.getLevel() != null) pose.update(loaded.model(), anchor, clock(anchor));
                        return pose.animator;
                    },
                    anchor -> states.get(anchor).controls::apply,
                    anchor -> states.get(anchor).layers);
        });
    }

    private static double clock(RealityAnchorBlockEntity anchor) {
        return anchor.getLevel().getGameTime() + (double) Minecraft.getInstance().getFrameTime();
    }

    public static Controls controls(RealityAnchorBlockEntity anchor) {
        var loaded = BBModelResources.get(MODEL);
        return anchor == null || anchor.getLevel() == null || loaded == null
                ? OFF : sample(loaded.model(), anchor, clock(anchor));
    }

    public static BBAnimator.BoneOverride foldedControls() {
        return OFF::apply;
    }

    private static Controls sample(BBModel model, RealityAnchorBlockEntity anchor, double now) {
        return sample(model, anchor.isOn(ANCHOR), anchor.isOn(LOCK), anchor.isOn(STABILIZE),
                anchor.motionStart(), anchor.controlsStart(), anchor.retractFromDeploy(), anchor.retractFromTest(), now);
    }

    static Controls sample(BBModel model, boolean on, boolean locked, boolean stabilized,
                           long motionStart, long testStart, long retractFromDeploy, long retractFromTest, double now) {
        var clips = model.clips();
        Clip motion = clips.get(on ? DEPLOY : RETRACT);
        double travel = elapsed(now, motionStart);
        boolean moving = motion != null && travel < motion.length();
        Clip idle = clips.get(IDLE);
        Clip test = clips.get(CONTROLS_TEST);
        float needle = LEFT;
        if (on) {
            needle = poweredNeedle(motion, idle, motionStart, now);
        } else if (travel < NEEDLE_RETURN_TICKS) {
            // Reconstruct the switch-off angle even if no earlier frames were rendered.
            float start = poweredNeedle(clips.get(DEPLOY), idle, retractFromDeploy, motionStart);
            start = testedNeedle(test, elapsed(motionStart, retractFromTest), start);
            float remaining = 1 - (float) (travel / NEEDLE_RETURN_TICKS);
            needle = Mth.lerp(1 - remaining * remaining, start, LEFT);
        }
        float anchor = moving ? switchFraction(motion, ANCHOR, travel, on ? 1 : 0) : on ? 1 : 0;
        float lock = on && locked ? 1 : 0;
        float stabilize = on && stabilized ? 1 : 0;

        double testTime = elapsed(now, testStart);
        if (test != null && testTime < test.length()) {
            needle = testedNeedle(test, testTime, needle);
            anchor = testLever(test, ANCHOR, testTime, anchor);
            lock = testLever(test, LOCK, testTime, lock);
            stabilize = testLever(test, STABILIZE, testTime, stabilize);
        }
        return new Controls(needle, anchor, lock, stabilize);
    }

    private static double elapsed(double now, long start) {
        return start == NO_ANIMATION ? Double.POSITIVE_INFINITY : Math.max(0, now - start);
    }

    private static float idleNeedle(Clip clip, double tick) {
        return NEEDLE_REST_ANGLE + zDegrees(clip, tick);
    }

    private static float poweredNeedle(Clip deploy, Clip idle, long start, double now) {
        double travel = elapsed(now, start);
        double length = deploy == null ? 0 : deploy.length();
        if (travel < length) return sweep(deploy, travel, LEFT, idleNeedle(idle, 0));
        return idleNeedle(idle, start == NO_ANIMATION ? now : travel - length);
    }

    private static float testedNeedle(Clip test, double elapsed, float needle) {
        return test != null && elapsed < test.length() ? sweep(test, elapsed, needle, needle) : needle;
    }

    private static float sweep(Clip clip, double tick, float from, float to) {
        // The authored sweep goes from 0 to -67 degrees. Map it across the visible scale.
        float swing = Mth.clamp(-zDegrees(clip, tick) / 67F, 0, 1);
        float start = Mth.lerp((float) Mth.clamp((clip.length() - tick) / 5, 0, 1), to, from);
        return Mth.lerp(swing, start, RIGHT);
    }

    private static float zDegrees(Clip clip, double tick) {
        return clip == null ? 0 : (float) Math.toDegrees(clip.sample(NEEDLE, Channel.ROTATION, tick, ZERO).z());
    }

    private static float switchFraction(Clip clip, int index, double tick, float fallback) {
        var value = clip.sample(SWITCH_BONES[index], Channel.ROTATION, tick, null);
        return value == null ? fallback : Mth.clamp(value.x() / SWITCH_ON, 0, 1);
    }

    private static float testLever(Clip test, int index, double elapsed, float position) {
        float inversion = 1 - switchFraction(test, index, elapsed, 1);
        return Mth.lerp(inversion, position, 1 - position);
    }

    public record Controls(float needleDegrees, float anchor, float lock, float stabilize) {
        public float lever(int index) {
            return switch (index) {
                case ANCHOR -> anchor;
                case LOCK -> lock;
                case STABILIZE -> stabilize;
                default -> 0;
            };
        }

        private void apply(String bone, BBAnimator.Pose pose) {
            switch (bone) {
                case NEEDLE -> pose.rotation(new Vec(0, 0, (float) Math.toRadians(needleDegrees - NEEDLE_REST_ANGLE)));
                case "switch_1" -> pose.rotation(new Vec(SWITCH_ON * anchor, 0, 0));
                case "switch_2" -> pose.rotation(new Vec(SWITCH_ON * lock, 0, 0));
                case "switch_3" -> pose.rotation(new Vec(SWITCH_ON * stabilize, 0, 0));
            }
        }
    }

    private static final class ModelPose {
        private BBModel model;
        private final BBAnimator animator = new BBAnimator();
        private long motionStart = NO_ANIMATION;
        private boolean on;
        private Controls controls = OFF;
        private List<BBRenderLayer> layers = List.of();

        private void update(BBModel nextModel, RealityAnchorBlockEntity anchor, double now) {
            boolean nextOn = anchor.isOn(ANCHOR);
            Clip motion = nextModel.clips().get(nextOn ? DEPLOY : RETRACT);
            double elapsed = elapsed(now, anchor.motionStart());
            var mechanism = animator.controller("mechanism");
            var idle = animator.controller(IDLE);
            if (model != nextModel || motionStart != anchor.motionStart() || on != nextOn) {
                if (motion != null) mechanism.seek(motion, now, Math.min(elapsed, motion.length()));
                else mechanism.stop(now, 0);
                idle.stop(now, 0);
                model = nextModel;
                motionStart = anchor.motionStart();
                on = nextOn;
            }
            if (on && idle.clip() == null && (motion == null || elapsed >= motion.length())) {
                Clip clip = model.clips().get(IDLE);
                if (clip != null) idle.seek(clip, now, motionStart == NO_ANIMATION ? now : elapsed - (motion == null ? 0 : motion.length()));
            }
            animator.update(now, null);
            controls = sample(model, anchor, now);
            if (on) {
                float extension = Mth.clamp(1 + animator.pose("top_cap").position().y() * 16F / 8.98F, 0, 1);
                float pulse = 0.88F + 0.12F * (float) Math.cos(now * Math.PI / 12);
                layers = List.of(new EmissiveLayer(1F, 0.98F, 0.94F, (0.5F + 0.5F * extension) * pulse));
            } else {
                layers = List.of();
            }
        }
    }
}

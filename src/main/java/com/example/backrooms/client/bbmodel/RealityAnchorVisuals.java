package com.example.backrooms.client.bbmodel;

import com.example.backrooms.Backrooms;
import com.example.backrooms.block.entity.ModBlockEntities;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity.Motion;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Clip;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;
import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.render.BBBlockEntityRenderer;
import com.example.backrooms.client.bbmodel.render.BBModelResources;
import com.example.backrooms.client.bbmodel.render.BBRenderLayer;
import com.example.backrooms.client.bbmodel.render.EmissiveLayer;
import com.example.backrooms.world.level0.Level0SaveData;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.CONTROLS;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.CONTROLS_TEST;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.DEPLOY;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.MECHANISM;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.NO_ANIMATION;
import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.RETRACT;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RealityAnchorVisuals {
    public static final ResourceLocation MODEL = new ResourceLocation(Backrooms.MOD_ID, "bbmodels/reality_anchor.bbmodel");
    private static final String IDLE = "idle_powered";

    private RealityAnchorVisuals() {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        var type = ModBlockEntities.REALITY_ANCHOR.get();
        BBAnimationTargets.registerBlock(type, RealityAnchorBlockEntity.class, RealityAnchorBlockEntity::acceptVisualTrigger);
        event.registerBlockEntityRenderer(type, context -> {
            Map<RealityAnchorBlockEntity, VisualState> states = new WeakHashMap<>();
            return new BBBlockEntityRenderer<>(MODEL,
                    anchor -> {
                        var loaded = BBModelResources.get(MODEL);
                        var state = states.computeIfAbsent(anchor, ignored -> new VisualState());
                        if (loaded != null && anchor.getLevel() != null) {
                            double now = anchor.getLevel().getGameTime() + (double) Minecraft.getInstance().getFrameTime();
                            state.update(loaded.model(), anchor, now);
                        }
                        return state.animator;
                    },
                    anchor -> {
                        VisualState state = states.get(anchor);
                        if (state == null || !state.idling || state.testing) return null;
                        double range = Level0SaveData.ANCHOR_RADIUS_MAX - Level0SaveData.ANCHOR_RADIUS_MIN;
                        float radiusRatio = (float) ((anchor.getRadiusChunks() - Level0SaveData.ANCHOR_RADIUS_MIN) / range);
                        return gaugeOverride(radiusRatio);
                    },
                    anchor -> {
                        VisualState state = states.get(anchor);
                        return state == null ? List.of() : state.layers;
                    });
        });
    }

    public static BBAnimator.BoneOverride gaugeOverride(float output) {
        float delta = (float) Math.toRadians(48 * (0.5F - Math.max(0, Math.min(1, output))));
        return (bone, pose) -> {
            if ("gauge_needle".equals(bone)) {
                Vec rotation = pose.rotation();
                pose.rotation(new Vec(rotation.x(), rotation.y(), rotation.z() + delta));
            }
        };
    }

    private static final class VisualState {
        private BBModel model;
        private BBAnimator animator = new BBAnimator();
        private Motion motion;
        private long testStart = NO_ANIMATION;
        private boolean idling;
        private boolean testing;
        private List<BBRenderLayer> layers = List.of();

        private void update(BBModel nextModel, RealityAnchorBlockEntity anchor, double now) {
            boolean fresh = model != nextModel;
            if (fresh) {
                model = nextModel;
                animator = new BBAnimator();
                motion = null;
                testStart = NO_ANIMATION;
                idling = false;
                testing = false;
            }

            var mechanism = animator.controller(MECHANISM);
            var idle = animator.controller(IDLE);
            var controls = animator.controller(CONTROLS);
            Motion nextMotion = anchor.motion();
            if (!nextMotion.equals(motion)) {
                Clip clip = model.clips().get(nextMotion.extended() ? DEPLOY : RETRACT);
                if (clip != null && nextMotion.startTick() != NO_ANIMATION) {
                    double elapsed = Math.max(0, now - nextMotion.startTick());
                    if (fresh || elapsed >= clip.length() || (motion != null
                            && motion.startTick() == NO_ANIMATION && nextMotion.extended())) {
                        mechanism.seek(clip, now, elapsed);
                    } else {
                        mechanism.play(clip, now, 4);
                    }
                } else if (clip != null && !nextMotion.extended()) {
                    mechanism.seek(clip, now, clip.length());
                } else {
                    mechanism.stop(now, 0);
                }
                motion = nextMotion;
            }

            boolean resting = motion.startTick() == NO_ANIMATION || mechanism.finished(now);
            if (resting != idling) {
                Clip idleClip = model.clips().get(IDLE);
                if (resting && idleClip != null) {
                    if (fresh) {
                        Clip motionClip = mechanism.clip();
                        double idleStart = motionClip == null || motion.startTick() == NO_ANIMATION
                                ? 0 : motion.startTick() + motionClip.length();
                        idle.seek(idleClip, now, Math.max(0, now - idleStart));
                    } else {
                        idle.play(idleClip, now, 4);
                    }
                } else {
                    idle.stop(now, 4);
                }
                idling = resting;
            }

            if (testStart != anchor.controlsStart()) {
                testStart = anchor.controlsStart();
                Clip clip = model.clips().get(CONTROLS_TEST);
                double elapsed = now - testStart;
                if (clip != null && testStart != NO_ANIMATION && elapsed < clip.length()) {
                    if (fresh) controls.seek(clip, now, Math.max(0, elapsed));
                    else controls.play(clip, now, 3);
                    testing = true;
                } else if (testing) {
                    controls.stop(now, 5);
                    testing = false;
                }
            }
            if (testing && controls.finished(now)) {
                controls.stop(now, 5);
                testing = false;
            }

            animator.update(now, null);
            float extension = Math.max(0, Math.min(1, 1 + animator.pose("top_cap").position().y() * 16F / 8.98F));
            float pulse = 0.88F + 0.12F * (float) Math.cos(now * Math.PI / 12);
            layers = List.of(new EmissiveLayer(1F, 0.98F, 0.94F, (0.5F + 0.5F * extension) * pulse));
        }
    }
}

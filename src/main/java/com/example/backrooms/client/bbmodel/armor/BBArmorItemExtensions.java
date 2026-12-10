package com.example.backrooms.client.bbmodel.armor;

import com.example.backrooms.Backrooms;
import com.example.backrooms.client.bbmodel.animation.BBAnimations;
import com.example.backrooms.client.bbmodel.animation.BBAnimator;
import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.render.BBModelResources;
import java.lang.ref.WeakReference;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

public class BBArmorItemExtensions implements IClientItemExtensions {
    private static final Map<LivingEntity, EnumMap<EquipmentSlot, State>> STATES = new WeakHashMap<>();

    private final Supplier<ResourceLocation> modelId;
    private final Supplier<ResourceLocation> emissiveMask;
    private WeakReference<BBModelResources.Loaded> previousLoad = new WeakReference<>(null);
    private Selection selection;

    public BBArmorItemExtensions(Supplier<ResourceLocation> modelId, Supplier<ResourceLocation> emissiveMask) {
        this.modelId = Objects.requireNonNull(modelId);
        this.emissiveMask = Objects.requireNonNull(emissiveMask);
    }

    @Override
    public final HumanoidModel<?> getHumanoidArmorModel(LivingEntity wearer, ItemStack stack, EquipmentSlot slot,
                                                       HumanoidModel<?> original) {
        var loaded = BBModelResources.get(modelId.get());
        var chosen = select(loaded, slot);
        if (chosen == null) {
            clear(wearer, slot);
            return original;
        }

        var slots = STATES.computeIfAbsent(wearer, ignored -> new EnumMap<>(EquipmentSlot.class));
        State state = slots.get(slot);
        if (state == null || state.owner != this || state.stack.get() != stack || state.loaded != loaded) {
            state = new State(this, stack, loaded, chosen, slot);
            slots.put(slot, state);
        }
        state.model.takeBaseRendered();
        double now = Math.max(state.time, wearer.level().getGameTime() + (double) Minecraft.getInstance().getFrameTime());
        if (state.time != now) {
            state.time = now;
            BBAnimator animator = state.animator;
            animate(wearer, stack, slot, loaded.model(), animator, now);
            animator.update(now, (controller, event) -> onAnimationEvent(wearer, stack, slot, controller, event));
        }
        // Forge's default getGenericArmorModel copies the already posed, slot-filtered original onto this model.
        return state.model;
    }

    protected void animate(LivingEntity wearer, ItemStack stack, EquipmentSlot slot,
                           BBModel model, BBAnimator animator, double now) {
        var idle = model.clips().get("idle");
        if (idle != null) {
            var controller = animator.controller("idle");
            if (controller.clip() != idle) controller.play(idle, now, 0);
        }
    }

    protected void onAnimationEvent(LivingEntity wearer, ItemStack stack, EquipmentSlot slot,
                                    String controller, BBAnimations.Event event) {}

    @Nullable
    public static String armorTexture(ItemStack stack, EquipmentSlot slot, @Nullable String type) {
        if (type != null || !(IClientItemExtensions.of(stack) instanceof BBArmorItemExtensions extension)) return null;
        var chosen = extension.select(BBModelResources.get(extension.modelId.get()), slot);
        return chosen == null ? null : chosen.atlases().get(slot).toString();
    }

    @Nullable
    static State renderedState(LivingEntity wearer, EquipmentSlot slot) {
        var slots = STATES.get(wearer);
        if (slots == null) return null;
        var state = slots.get(slot);
        if (state == null) return null;
        if (state.stack.get() != wearer.getItemBySlot(slot)) {
            clear(wearer, slot);
            return null;
        }
        return state.model.takeBaseRendered() ? state : null;
    }

    private static void clear(LivingEntity wearer, EquipmentSlot slot) {
        var slots = STATES.get(wearer);
        if (slots != null) {
            slots.remove(slot);
            if (slots.isEmpty()) STATES.remove(wearer);
        }
    }

    @Nullable
    private Selection select(@Nullable BBModelResources.Loaded loaded, EquipmentSlot slot) {
        if (loaded == null) return null;
        if (loaded != previousLoad.get()) {
            previousLoad = new WeakReference<>(loaded);
            selection = select(loaded);
        }
        return selection != null && selection.atlases().containsKey(slot) ? selection : null;
    }

    @Nullable
    private Selection select(BBModelResources.Loaded loaded) {
        var rootNames = new HashSet<String>();
        var texturesBySlot = new EnumMap<EquipmentSlot, Set<ResourceLocation>>(EquipmentSlot.class);
        for (var root : loaded.model().roots()) {
            rootNames.add(root.name());
            EquipmentSlot slot = BBArmorModel.slotFor(root.name());
            if (slot != null) {
                var textures = texturesBySlot.computeIfAbsent(slot, ignored -> new HashSet<>());
                collectAtlases(loaded, root, textures);
            }
        }
        var atlases = new EnumMap<EquipmentSlot, ResourceLocation>(EquipmentSlot.class);
        texturesBySlot.forEach((slot, textures) -> {
            if (textures.size() == 1 && !textures.contains(MissingTextureAtlasSprite.getLocation())) {
                atlases.put(slot, textures.iterator().next());
            }
        });
        if (atlases.isEmpty()) return null;
        var mask = emissiveMask.get();
        if (mask != null && (!isSafeMask(mask)
            || Minecraft.getInstance().getResourceManager().getResource(mask).isEmpty())) mask = null;
        return new Selection(Set.copyOf(rootNames), Map.copyOf(atlases), mask);
    }

    private static boolean isSafeMask(ResourceLocation id) {
        String path = id.getPath();
        if (!Backrooms.MOD_ID.equals(id.getNamespace()) || !path.endsWith(".png")
            || !(path.startsWith("textures/") || path.startsWith("bbmodels/"))) return false;
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return false;
        }
        return true;
    }

    private static void collectAtlases(BBModelResources.Loaded loaded, BBModel.Bone bone, Set<ResourceLocation> out) {
        var textures = loaded.model().textures();
        for (var quad : bone.quads()) {
            int texture = quad.texture();
            if (texture >= 0 && texture < textures.size()
                    && textures.get(texture).emission() == BBModel.Emission.MASK) continue;
            out.add(loaded.texture(texture));
        }
        for (var child : bone.children()) collectAtlases(loaded, child, out);
    }

    static final class State {
        private final BBArmorItemExtensions owner;
        private final WeakReference<ItemStack> stack;
        private final BBModelResources.Loaded loaded;
        private final BBAnimator animator = new BBAnimator();
        final BBArmorModel model;
        @Nullable
        final ResourceLocation emissiveMask;
        private double time = Double.NEGATIVE_INFINITY;

        private State(BBArmorItemExtensions owner, ItemStack stack, BBModelResources.Loaded loaded, Selection selection,
                      EquipmentSlot slot) {
            this.owner = owner;
            this.stack = new WeakReference<>(stack);
            this.loaded = loaded;
            this.model = new BBArmorModel(loaded, selection.rootNames(), slot, animator, selection.atlases().get(slot));
            this.emissiveMask = selection.emissiveMask();
        }
    }

    private record Selection(Set<String> rootNames, Map<EquipmentSlot, ResourceLocation> atlases,
                              @Nullable ResourceLocation emissiveMask) {}
}

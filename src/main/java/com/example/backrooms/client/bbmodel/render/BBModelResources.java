package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.Backrooms;
import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.model.BBModel.Texture;
import com.example.backrooms.client.bbmodel.model.BBModelParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class BBModelResources {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DIRECTORY = "bbmodels";
    private static final String PNG_DATA = "data:image/png;base64,";
    private static final int MAX_PNG_BYTES = 16 * 1024 * 1024;
    private static final int MAX_PNG_SIDE = 4096;
    private static final List<String> BASE_SUFFIXES = List.of("_albedo", "_diffuse", "_basecolor", "_base_color", "_color");
    private static final List<String> GLOW_SUFFIXES = List.of("_emissive", "_glow", "_e");
    private static volatile Map<ResourceLocation, Loaded> models = Map.of();

    private BBModelResources() {}

    @Nullable
    public static Loaded get(ResourceLocation id) {
        return models.get(id);
    }

    @SubscribeEvent
    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new Listener());
    }

    public static final class Loaded {
        private final BBModel model;
        private final BBGeometry geometry;
        private final List<Material> materials;

        private Loaded(BBModel model, BBGeometry geometry, List<Material> materials) {
            this.model = model;
            this.geometry = geometry;
            this.materials = List.copyOf(materials);
        }

        public BBModel model() {
            return model;
        }

        public ResourceLocation texture(int index) {
            return index >= 0 && index < materials.size() ? materials.get(index).id : MissingTextureAtlasSprite.getLocation();
        }

        BBGeometry geometry() {
            return geometry;
        }

        Material material(int index) {
            return materials.get(index);
        }
    }

    record Material(ResourceLocation id, RenderType base, @Nullable RenderType emissive) {
        private Material(ResourceLocation id) {
            this(id, RenderType.entityCutoutNoCull(id),
                    id.equals(MissingTextureAtlasSprite.getLocation()) ? null : RenderType.entityTranslucentEmissive(id, false));
        }
    }

    private static final class Listener extends SimplePreparableReloadListener<Map<ResourceLocation, Prepared>> {
        private Set<ResourceLocation> dynamicTextures = Set.of();

        @Override
        protected Map<ResourceLocation, Prepared> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Map<ResourceLocation, Prepared> prepared = new HashMap<>();
            manager.listResources(DIRECTORY, BBModelResources::isModel).forEach((id, resource) -> {
                try (Reader reader = resource.openAsReader()) {
                    BBModel model = BBModelParser.parse(reader);
                    prepared.put(id, prepareModel(manager, id, model));
                } catch (IOException | RuntimeException ex) {
                    LOGGER.warn("Could not load Blockbench model {}", id, ex);
                }
            });
            return prepared;
        }

        @Override
        protected void apply(Map<ResourceLocation, Prepared> prepared, ResourceManager manager, ProfilerFiller profiler) {
            TextureManager textureManager = Minecraft.getInstance().getTextureManager();
            Set<ResourceLocation> currentDynamic = new HashSet<>();
            Map<ResourceLocation, Loaded> loaded = new HashMap<>();
            Map<ResourceLocation, Material> materialsById = new HashMap<>();
            prepared.forEach((id, entry) -> {
                List<Material> materials = new ArrayList<>(entry.textures.size());
                for (TextureSource source : entry.textures) {
                    ResourceLocation texture = source.id;
                    if (source.png != null && !uploadTexture(source, textureManager, currentDynamic)) {
                        texture = MissingTextureAtlasSprite.getLocation();
                    }
                    materials.add(materialsById.computeIfAbsent(texture, Material::new));
                }
                loaded.put(id, new Loaded(entry.model, entry.geometry, materials));
            });
            models = Map.copyOf(loaded);
            for (ResourceLocation id : dynamicTextures) {
                if (!currentDynamic.contains(id)) textureManager.release(id);
            }
            dynamicTextures = Set.copyOf(currentDynamic);
        }
    }

    static Prepared prepareModel(ResourceManager manager, ResourceLocation id, BBModel model) {
        List<Texture> declared = model.textures();
        List<TextureSource> textures = new ArrayList<>();
        Map<String, Integer> glows = new HashMap<>();
        int[] companions = new int[declared.size()];
        Arrays.fill(companions, -1);
        for (int i = 0; i < declared.size(); i++) {
            textures.add(resolveTexture(manager, id, declared.get(i), i));
        }
        for (int i = 0; i < declared.size(); i++) {
            Texture texture = declared.get(i);
            TextureSource source = textures.get(i);
            if (!texture.emissive() || source == TextureSource.MISSING) continue;
            int glow = i;
            if (texture.emission() == BBModel.Emission.INVERTED_ALPHA) {
                try {
                    var split = BBEmissiveTexture.split(readPng(manager, source));
                    textures.set(i, new TextureSource(runtimeTexture(id, i + "_base"), split.base()));
                    glow = textures.size();
                    textures.add(new TextureSource(runtimeTexture(id, i + "_glow"), split.glow()));
                } catch (IOException | RuntimeException ex) {
                    LOGGER.warn("Could not decode Blockbench emissive texture {} for model {}", source.id, id, ex);
                    textures.set(i, TextureSource.MISSING);
                    continue;
                }
            }
            companions[i] = glow;
            glows.putIfAbsent(stem(texture.name(), GLOW_SUFFIXES), glow);
        }
        for (int i = 0; i < declared.size(); i++) {
            Texture texture = declared.get(i);
            if (texture.emissive()) continue;
            Integer glow = glows.get(stem(texture.name(), BASE_SUFFIXES));
            if (glow != null) {
                companions[i] = glow;
            } else {
                ResourceLocation companion = findCompanion(manager, textures.get(i).id);
                if (companion != null) {
                    companions[i] = textures.size();
                    textures.add(new TextureSource(companion, null));
                }
            }
        }
        int missingMaterial = textures.size();
        textures.add(TextureSource.MISSING);
        return new Prepared(model, BBGeometry.bake(model.roots(), companions, missingMaterial), List.copyOf(textures));
    }

    private static boolean isModel(ResourceLocation id) {
        String path = id.getPath();
        return id.getNamespace().equals(Backrooms.MOD_ID) && path.startsWith(DIRECTORY + "/")
                && path.endsWith(".bbmodel") && isSafePath(path);
    }

    private static TextureSource resolveTexture(ResourceManager manager, ResourceLocation model, Texture texture, int index) {
        ResourceLocation png = findTexture(manager, model, texture.path());
        if (png == null) png = findTexture(manager, model, texture.name());
        if (png != null) return new TextureSource(png, null);
        if (texture.source() != null) {
            try {
                byte[] embedded = decodePng(texture.source());
                return new TextureSource(runtimeTexture(model, Integer.toString(index)), embedded);
            } catch (IllegalArgumentException ex) {
                LOGGER.warn("Invalid embedded PNG for model {} texture {}: {}", model, index, ex.getMessage());
                return TextureSource.MISSING;
            }
        }
        LOGGER.warn("Missing PNG for model {} texture {}", model, index);
        return TextureSource.MISSING;
    }

    @Nullable
    private static ResourceLocation findTexture(ResourceManager manager, ResourceLocation model, @Nullable String reference) {
        ResourceLocation id = pngLocation(model, reference);
        if (id == null) return null;
        if (id.getPath().startsWith(DIRECTORY + "/")) {
            var shared = new ResourceLocation(id.getNamespace(), "textures/" + id.getPath());
            if (manager.getResource(shared).isPresent()) return shared;
        }
        return manager.getResource(id).isPresent() ? id : null;
    }

    private static ResourceLocation runtimeTexture(ResourceLocation model, String name) {
        return new ResourceLocation(Backrooms.MOD_ID, "bbmodel_runtime/" + model.getPath() + "/" + name + ".png");
    }

    @Nullable
    static ResourceLocation pngLocation(ResourceLocation model, @Nullable String reference) {
        if (!isModel(model) || reference == null) return null;
        String path;
        if (reference.startsWith(Backrooms.MOD_ID + ":")) {
            path = reference.substring(Backrooms.MOD_ID.length() + 1);
            if (!path.startsWith(DIRECTORY + "/") && !path.startsWith("textures/")) return null;
        } else {
            if (!isSafePath(reference)) return null;
            String modelPath = model.getPath();
            path = modelPath.substring(0, modelPath.lastIndexOf('/') + 1) + reference;
        }
        return isSafePath(path) && path.endsWith(".png") ? new ResourceLocation(Backrooms.MOD_ID, path) : null;
    }

    private static boolean isSafePath(String path) {
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) return false;
            for (int i = 0; i < segment.length(); i++) {
                char c = segment.charAt(i);
                if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.')) return false;
            }
        }
        return true;
    }

    private static String stem(String name, List<String> suffixes) {
        int slash = name.lastIndexOf('/');
        String file = name.substring(slash + 1);
        String root = file.endsWith(".png") ? file.substring(0, file.length() - 4) : file;
        for (String suffix : suffixes) {
            if (root.endsWith(suffix)) return root.substring(0, root.length() - suffix.length());
        }
        return root;
    }

    @Nullable
    private static ResourceLocation findCompanion(ResourceManager manager, ResourceLocation base) {
        String path = base.getPath();
        if (!base.getNamespace().equals(Backrooms.MOD_ID) || path.startsWith("bbmodel_runtime/")) return null;
        String directory = path.substring(0, path.lastIndexOf('/') + 1);
        String baseStem = stem(path, BASE_SUFFIXES);
        for (String suffix : GLOW_SUFFIXES) {
            ResourceLocation candidate = new ResourceLocation(Backrooms.MOD_ID, directory + baseStem + suffix + ".png");
            if (!candidate.equals(base) && manager.getResource(candidate).isPresent()) return candidate;
        }
        return null;
    }

    private static byte[] decodePng(String source) {
        int encoded = source.length() - PNG_DATA.length();
        if (!source.startsWith(PNG_DATA) || encoded > (MAX_PNG_BYTES + 2) / 3 * 4) {
            throw new IllegalArgumentException("Expected a bounded base64 PNG data URI");
        }
        return validatePng(Base64.getDecoder().decode(source.substring(PNG_DATA.length())));
    }

    private static byte[] readPng(ResourceManager manager, TextureSource source) throws IOException {
        if (source.png != null) return source.png;
        try (var stream = manager.open(source.id)) {
            return validatePng(stream.readNBytes(MAX_PNG_BYTES + 1));
        }
    }

    private static byte[] validatePng(byte[] png) {
        ByteBuffer header = ByteBuffer.wrap(png);
        if (png.length < 24 || png.length > MAX_PNG_BYTES || header.getLong() != 0x89504E470D0A1A0AL
                || header.getInt() != 13 || header.getInt() != 0x49484452) {
            throw new IllegalArgumentException("Invalid PNG header");
        }
        int width = header.getInt();
        int height = header.getInt();
        if (width < 1 || height < 1 || width > MAX_PNG_SIDE || height > MAX_PNG_SIDE) {
            throw new IllegalArgumentException("PNG dimensions out of range");
        }
        return png;
    }

    private static boolean uploadTexture(TextureSource source, TextureManager manager, Set<ResourceLocation> active) {
        NativeImage image = null;
        DynamicTexture texture = null;
        try {
            image = NativeImage.read(new ByteArrayInputStream(source.png));
            texture = new DynamicTexture(image);
            manager.register(source.id, texture);
            active.add(source.id);
            return true;
        } catch (IOException | RuntimeException ex) {
            if (texture != null) texture.close();
            else if (image != null) image.close();
            LOGGER.warn("Could not upload Blockbench texture {}", source.id, ex);
            return false;
        }
    }

    record Prepared(BBModel model, BBGeometry geometry, List<TextureSource> textures) {}

    record TextureSource(ResourceLocation id, @Nullable byte[] png) {
        private static final TextureSource MISSING = new TextureSource(MissingTextureAtlasSprite.getLocation(), null);
    }
}

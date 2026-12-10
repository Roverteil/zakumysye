package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.model.BBModelParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

public final class BBModelTextureRegression {
    private static final ResourceLocation ANCHOR = new ResourceLocation("backrooms", "bbmodels/reality_anchor.bbmodel");
    private static final ResourceLocation ALBEDO = new ResourceLocation("backrooms", "textures/bbmodels/ra1_albedo.png");
    private static final ResourceLocation LIGHTS = new ResourceLocation("backrooms", "textures/bbmodels/ra1_blockbench_lights.png");

    public static void main(String[] args) throws IOException {
        BBModel anchor;
        try (var reader = new InputStreamReader(asset(ANCHOR), StandardCharsets.UTF_8)) {
            anchor = BBModelParser.parse(reader);
        }
        anchorTextures(anchor, ResourceManager.Empty.INSTANCE);
        var shared = new SharedAnchorTextures();
        anchorTextures(anchor, shared);
        assert BBModelResources.prepareModel(shared, ANCHOR, anchor).textures().get(0).id().equals(ALBEDO);
        alphaThreshold();
        ordinaryMask(anchor);
    }

    private static void anchorTextures(BBModel anchor, ResourceManager manager) throws IOException {
        assert anchor.textures().get(1).emission() == BBModel.Emission.INVERTED_ALPHA;
        var prepared = BBModelResources.prepareModel(manager, ANCHOR, anchor);
        assert prepared.textures().size() == 4;
        var base = image(prepared.textures().get(1).png());
        var glow = image(prepared.textures().get(2).png());
        assert base.getWidth() == 256 && base.getHeight() == 256;
        assert glow.getWidth() == 256 && glow.getHeight() == 256;
        assert base.getRGB(34, 154) == 0xFF78D0E4;
        assert glow.getRGB(34, 154) == 0xE678D0E4;
        assert glow.getRGB(248, 202) == 0x73CE530F;
        assert base.getRGB(0, 0) >>> 24 == 0 && glow.getRGB(0, 0) >>> 24 == 0;
        var bones = descendants(prepared.geometry().roots()).toList();
        for (int i = 1; i <= 3; i++) {
            String name = "energy_band_" + i;
            var band = bones.stream().filter(bone -> bone.source().name().equals(name)).findFirst().orElseThrow();
            var emitter = band.base().stream().filter(surface -> surface.texture() == 1).findFirst().orElseThrow();
            assert emitter.quads().size() == 16 : name + ": " + emitter.quads().size();
            assert band.emissive().size() == 1 && band.emissive().get(0).texture() == 2;
            assert emitter.quads().equals(band.emissive().get(0).quads());
        }
    }

    private static void alphaThreshold() throws IOException {
        var source = new BufferedImage(4, 1, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, 4, 1, new int[] {0x00123456, 0x02123456, 0x03123456, 0xFF123456}, 0, 4);
        var bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(source, "png", bytes)) throw new IOException("No PNG writer");
        var split = BBEmissiveTexture.split(bytes.toByteArray());
        var base = image(split.base());
        var glow = image(split.glow());
        assert base.getRGB(0, 0) >>> 24 == 0 && glow.getRGB(0, 0) >>> 24 == 0;
        assert base.getRGB(1, 0) >>> 24 == 0 && glow.getRGB(1, 0) >>> 24 == 0;
        assert base.getRGB(2, 0) == 0xFF123456 && glow.getRGB(2, 0) == 0xFC123456;
        assert base.getRGB(3, 0) == 0xFF123456 && glow.getRGB(3, 0) >>> 24 == 0;
        for (int x = 0; x < 4; x++) {
            assert UnlitBBModelSprite.unlitPixel(source.getRGB(x, 0)) == base.getRGB(x, 0);
        }
    }

    private static void ordinaryMask(BBModel anchor) throws IOException {
        var lights = anchor.textures().get(1);
        var mask = new BBModel.Texture("ra1_emissive.png", BBModel.Emission.MASK, lights.source(), null, 256, 256);
        var model = new BBModel(anchor.roots(), anchor.clips(), List.of(anchor.textures().get(0), mask), anchor.displays());
        var prepared = BBModelResources.prepareModel(ResourceManager.Empty.INSTANCE, ANCHOR, model);
        assert prepared.textures().size() == 3;
        assert image(prepared.textures().get(1).png()).getRGB(34, 154) == 0x1978D0E4;
        var emitter = descendants(prepared.geometry().roots())
                .filter(bone -> bone.source().name().equals("energy_band_1")).findFirst().orElseThrow();
        assert emitter.emissive().get(0).texture() == 1;
    }

    private static Stream<BBGeometry.BakedBone> descendants(List<BBGeometry.BakedBone> bones) {
        return bones.stream().flatMap(bone -> Stream.concat(Stream.of(bone), descendants(bone.children())));
    }

    private static BufferedImage image(byte[] png) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(png));
    }

    private static InputStream asset(ResourceLocation id) throws IOException {
        var stream = BBModelTextureRegression.class.getResourceAsStream("/assets/" + id.getNamespace() + "/" + id.getPath());
        if (stream == null) throw new IOException("Missing " + id);
        return stream;
    }

    private record SharedAnchorTextures() implements ResourceManager {
        @Override public Set<String> getNamespaces() { return Set.of("backrooms"); }
        @Override public Optional<Resource> getResource(ResourceLocation id) {
            return ALBEDO.equals(id) || LIGHTS.equals(id) ? Optional.of(new Resource(null, () -> asset(id))) : Optional.empty();
        }
        @Override public List<Resource> getResourceStack(ResourceLocation id) { return getResource(id).stream().toList(); }
        @Override public Map<ResourceLocation, Resource> listResources(String path, Predicate<ResourceLocation> filter) {
            return Map.of();
        }
        @Override public Map<ResourceLocation, List<Resource>> listResourceStacks(String path, Predicate<ResourceLocation> filter) {
            return Map.of();
        }
        @Override public Stream<PackResources> listPacks() { return Stream.empty(); }
    }
}

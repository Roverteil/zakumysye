package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.Backrooms;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterTextureAtlasSpriteLoadersEvent;
import net.minecraftforge.client.textures.ForgeTextureMetadata;
import net.minecraftforge.client.textures.ITextureAtlasSpriteLoader;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class UnlitBBModelSprite extends TextureAtlasSprite {
    private UnlitBBModelSprite(ResourceLocation atlas, SpriteContents contents, int width, int height, int x, int y) {
        super(atlas, contents, width, height, x, y);
    }

    @SubscribeEvent
    public static void register(RegisterTextureAtlasSpriteLoadersEvent event) {
        event.register("unlit_bbmodel", new ITextureAtlasSpriteLoader() {
            @Override
            public SpriteContents loadContents(ResourceLocation name, Resource resource, FrameSize size, NativeImage image,
                                               AnimationMetadataSection animation, ForgeTextureMetadata metadata) {
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        image.setPixelRGBA(x, y, unlitPixel(image.getPixelRGBA(x, y)));
                    }
                }
                return new SpriteContents(name, size, image, animation, metadata);
            }

            @Override
            public TextureAtlasSprite makeSprite(ResourceLocation atlas, SpriteContents contents, int width, int height,
                                                int x, int y, int mipmapLevel) {
                return new UnlitBBModelSprite(atlas, contents, width, height, x, y);
            }
        });
    }

    static int unlitPixel(int rgba) {
        return (BBEmissiveTexture.baseAlpha(rgba >>> 24) << 24) | (rgba & 0x00FFFFFF);
    }
}

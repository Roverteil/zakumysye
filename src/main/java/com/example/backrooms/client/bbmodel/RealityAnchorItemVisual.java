package com.example.backrooms.client.bbmodel;

import com.example.backrooms.client.bbmodel.render.BBItemRenderer;
import com.example.backrooms.client.bbmodel.render.EmissiveLayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.List;
import java.util.Map;

public final class RealityAnchorItemVisual {
    private RealityAnchorItemVisual() {}

    public static IClientItemExtensions extension() {
        return new IClientItemExtensions() {
            private BBItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) {
                    renderer = new BBItemRenderer(RealityAnchorVisuals.MODEL, Map.of(),
                            List.of(new EmissiveLayer(1F, 0.98F, 0.94F, 0.9F)));
                }
                return renderer;
            }
        };
    }
}

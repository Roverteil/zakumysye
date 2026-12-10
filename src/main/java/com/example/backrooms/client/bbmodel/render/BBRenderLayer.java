package com.example.backrooms.client.bbmodel.render;

@FunctionalInterface
public interface BBRenderLayer {
    void render(BBModelRenderer.LayerContext context);
}

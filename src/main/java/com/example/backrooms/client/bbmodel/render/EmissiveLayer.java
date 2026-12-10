package com.example.backrooms.client.bbmodel.render;

public record EmissiveLayer(float red, float green, float blue, float alpha) implements BBRenderLayer {
    @Override
    public void render(BBModelRenderer.LayerContext context) {
        context.renderEmissive(red, green, blue, alpha);
    }
}

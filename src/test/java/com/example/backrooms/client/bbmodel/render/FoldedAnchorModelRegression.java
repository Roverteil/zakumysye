package com.example.backrooms.client.bbmodel.render;

import com.example.backrooms.client.bbmodel.model.BBModelParser;
import com.mojang.math.Axis;
import com.mojang.math.Transformation;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraftforge.client.model.IQuadTransformer;
import net.minecraftforge.client.textures.UnitTextureAtlasSprite;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

public final class FoldedAnchorModelRegression {
    public static void main(String[] args) throws Exception {
        var source = FoldedAnchorModelRegression.class.getResourceAsStream("/assets/backrooms/bbmodels/reality_anchor.bbmodel");
        assert source != null;
        try (var reader = new InputStreamReader(source, StandardCharsets.UTF_8)) {
            var geometry = new FoldedAnchorModel(BBModelParser.parse(reader));
            var north = new ArrayList<BakedQuad>();
            var east = new ArrayList<BakedQuad>();
            geometry.bakePose(Transformation.identity(), index -> UnitTextureAtlasSprite.INSTANCE, true, north::add);
            geometry.bakePose(new Transformation(null, Axis.YN.rotationDegrees(90), null, null),
                    index -> UnitTextureAtlasSprite.INSTANCE, true, east::add);
            assert north.size() == 3828 && north.size() == east.size();
            float maxY = 0;
            for (int face = 0; face < north.size(); face++) {
                var original = north.get(face);
                var rotated = east.get(face);
                for (int vertex = 0; vertex < 4; vertex++) {
                    int start = IQuadTransformer.STRIDE * vertex;
                    int pos = start + IQuadTransformer.POSITION;
                    float x = coordinate(original, pos), y = coordinate(original, pos + 1), z = coordinate(original, pos + 2);
                    maxY = Math.max(y, maxY);
                    assert Math.abs(coordinate(rotated, pos) - (1 - z)) < 1E-5;
                    assert Math.abs(coordinate(rotated, pos + 1) - y) < 1E-5;
                    assert Math.abs(coordinate(rotated, pos + 2) - x) < 1E-5;
                    assert original.getVertices()[start + IQuadTransformer.UV2] == 0 : "Baked light must be zero";
                }
            }
            assert Math.abs(maxY - 1.43875F) < 1E-5 : "Expected the folded, not deployed, height";
        }
    }

    private static float coordinate(BakedQuad quad, int offset) {
        return Float.intBitsToFloat(quad.getVertices()[offset]);
    }
}

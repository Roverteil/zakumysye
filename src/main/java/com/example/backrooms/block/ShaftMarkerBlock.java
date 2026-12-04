package com.example.backrooms.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

/**
 * Shaft marker: a fully invisible block with no collision.
 * RenderShape.INVISIBLE means no model is baked, so a marker left behind
 * by the legacy fallback or placed by hand before regeneration is harmless:
 * it is invisible, players can walk through it, it breaks easily, and it has
 * no drops (the loot table is intentionally omitted). Normally tryPlacePrefab
 * replaces it with air, a shaft, and a rim, so no marker remains after generation.
 */
public class ShaftMarkerBlock extends Block {
    public ShaftMarkerBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.NONE)
                .noOcclusion()
                .noCollission()
                .strength(0.5f)
                .sound(SoundType.WOOL));
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }
}

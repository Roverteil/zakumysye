package com.example.backrooms.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/**
 * Decorative version of the reality anchor with the same physical properties
 * (hardness 3.0, glass, requires the correct tool), but no light or chunk
 * freezing. It is a regular block with no block entity.
 * Placeholder texture: assets/backrooms/textures/block/deactivated_reality_anchor.png.
 */
public class DeactivatedRealityAnchorBlock extends Block {
    public DeactivatedRealityAnchorBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.DIAMOND)
                .strength(3.0F)
                .sound(SoundType.GLASS)
                .requiresCorrectToolForDrops());
    }
}

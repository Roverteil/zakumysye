package com.example.backrooms.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/**
 * Reality Failure 1 is Level 0's bedrock.
 * Like vanilla bedrock, it cannot be broken in survival or pushed by pistons
 * and has the same blast resistance.
 * Texture: assets/backrooms/textures/block/reality_failure_1.png.
 * Future reality_failure_2 and reality_failure_3 variants can reuse this class or template.
 */
public class RealityFailure1Block extends Block {
    public RealityFailure1Block() {
        super(BlockBehaviour.Properties.copy(net.minecraft.world.level.block.Blocks.BEDROCK)
                .mapColor(MapColor.COLOR_BLACK)
                .sound(SoundType.STONE));
    }
}

package com.example.backrooms.item;

import com.example.backrooms.client.bbmodel.RealityAnchorItemVisual;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.function.Consumer;

public final class RealityAnchorBlockItem extends BlockItem {
    public RealityAnchorBlockItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(RealityAnchorItemVisual.extension());
    }
}

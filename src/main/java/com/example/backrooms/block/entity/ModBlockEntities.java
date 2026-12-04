package com.example.backrooms.block.entity;

import com.example.backrooms.Backrooms;
import com.example.backrooms.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, Backrooms.MOD_ID);

    public static final RegistryObject<BlockEntityType<LampBlockEntity>> LAMP_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("lamp_block_entity", () ->
                    BlockEntityType.Builder.of(LampBlockEntity::new,
                                    Blocks.BUZZING_LAMP.get(), Blocks.STEADY_BUZZING_LAMP.get(),
                                    Blocks.TRAP_LAMP.get())
                            .build(null));

    public static final RegistryObject<BlockEntityType<RealityAnchorBlockEntity>> REALITY_ANCHOR =
            BLOCK_ENTITIES.register("reality_anchor", () ->
                    BlockEntityType.Builder.of(RealityAnchorBlockEntity::new,
                                    Blocks.REALITY_ANCHOR.get())
                            .build(null));

    public static void register(IEventBus eventBus) {
        BLOCK_ENTITIES.register(eventBus);
    }
}

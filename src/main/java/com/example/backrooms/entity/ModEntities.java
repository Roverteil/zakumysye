package com.example.backrooms.entity;

import com.example.backrooms.Backrooms;
import com.example.backrooms.config.YellowSlimeSettings;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {
    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Backrooms.MOD_ID);

    public static final RegistryObject<EntityType<YellowSlime>> YELLOW_SLIME = ENTITIES.register("yellow_slime",
            () -> EntityType.Builder.of(YellowSlime::new, MobCategory.MONSTER)
                    .sized(2.04F, 2.04F).clientTrackingRange(10)
                    .build(Backrooms.MOD_ID + ":yellow_slime"));

    private ModEntities() {
    }

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
        bus.addListener(ModEntities::registerAttributes);
        bus.addListener(ModEntities::registerSpawnPlacement);
        bus.addListener(ModEntities::loadMobSettings);
        MinecraftForge.EVENT_BUS.addListener(ModEntities::checkFinalizeSpawn);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, ModEntities::checkEntityJoin);
    }

    private static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(YELLOW_SLIME.get(), Monster.createMonsterAttributes().build());
    }

    private static void registerSpawnPlacement(SpawnPlacementRegisterEvent event) {
        event.register(YELLOW_SLIME.get(), SpawnPlacements.Type.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, YellowSlime::canSpawn,
                SpawnPlacementRegisterEvent.Operation.REPLACE);
    }

    private static void loadMobSettings(FMLCommonSetupEvent event) {
        event.enqueueWork(YellowSlimeSettings::load);
    }

    private static void checkFinalizeSpawn(MobSpawnEvent.FinalizeSpawn event) {
        if (event.getEntity() instanceof YellowSlime && !YellowSlimeSettings.configured().permitsSpawn(event.getSpawnType())) {
            event.setSpawnCancelled(true);
            event.setCanceled(true);
        }
    }

    private static void checkEntityJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof YellowSlime slime
                && !slime.allowJoin(event.getLevel().dimension(), event.loadedFromDisk())) {
            event.setCanceled(true);
        }
    }
}

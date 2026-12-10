package com.example.backrooms;

import com.example.backrooms.block.Blocks;
import com.example.backrooms.block.entity.ModBlockEntities;
import com.example.backrooms.entity.ModEntities;
import com.example.backrooms.item.Items;
import com.example.backrooms.menu.ModMenus;
import com.example.backrooms.network.BBAnimationNetwork;
import com.example.backrooms.command.BackroomsCommands;
import com.example.backrooms.world.BackroomsBeds;
import com.example.backrooms.world.gen.ModChunkGenerators;
import com.example.backrooms.world.level0.Level0Instability;
import com.example.backrooms.world.level0.Level0RegenScheduler;
import com.example.backrooms.world.level0.Level0SeclusionService;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

// The value here should match an entry in the META-INF/mods.toml file
@Mod("backrooms")
public class Backrooms
{
    public static final String MOD_ID = "backrooms";

    public Backrooms()
    {
        // Initialize configs first: chunk generation reads them.
        com.example.backrooms.config.BackroomsConfig.init();
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        // Register items and blocks through DeferredRegister.
        Items.register(modEventBus);
        Blocks.register(modEventBus);
        ModBlockEntities.register(modEventBus);
        ModMenus.register(modEventBus);
        ModEntities.register(modEventBus);
        Sounds.register(modEventBus);
        CreativeModeTabs.register(modEventBus);
        ModChunkGenerators.register(modEventBus);
        BBAnimationNetwork.register();

        // Methods annotated with @SubscribeEvent listen on the game event bus.
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new BackroomsBeds());
        MinecraftForge.EVENT_BUS.register(new Level0Instability());
        MinecraftForge.EVENT_BUS.register(new Level0RegenScheduler());
        MinecraftForge.EVENT_BUS.register(new Level0SeclusionService()); // Controlled by seclusion.enabled.
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        BackroomsCommands.register(event.getDispatcher());
    }
}

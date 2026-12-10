package com.example.backrooms.menu;

import com.example.backrooms.Backrooms;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public final class ModMenus {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Backrooms.MOD_ID);
    public static final RegistryObject<MenuType<RealityAnchorMenu>> REALITY_ANCHOR =
            MENUS.register("reality_anchor", () -> IForgeMenuType.create(RealityAnchorMenu::new));

    private ModMenus() {}

    public static void register(IEventBus bus) {
        MENUS.register(bus);
    }
}

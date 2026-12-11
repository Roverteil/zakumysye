package com.example.backrooms.item;

import com.example.backrooms.Backrooms;
import com.example.backrooms.entity.ModEntities;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.common.ForgeTier;
import net.minecraftforge.common.TierSortingRegistry;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.List;

public class Items {
    // Set up deferred item registration.
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, Backrooms.MOD_ID);

    // Queue the item for registration.
    public static final RegistryObject<Item> OLD_PLANKS = ITEMS.register("old_planks",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> RUST_METAL_SCRAP = ITEMS.register("rust_metal_scrap",
            () -> new Item(new Item.Properties()));

    public static final RegistryObject<Item> RUST_METAL_SCRAP_PICKAXE = ITEMS.register("rust_metal_scrap_pickaxe",
            () -> new PickaxeItem(RustScrapTier.INSTANCE, 1, -2.8F, new Item.Properties()));
    public static final RegistryObject<Item> RUST_METAL_SCRAP_AXE = ITEMS.register("rust_metal_scrap_axe",
            () -> new AxeItem(RustScrapTier.INSTANCE, 7.0F, -3.2F, new Item.Properties()));
    public static final RegistryObject<Item> RUST_METAL_SCRAP_SHOVEL = ITEMS.register("rust_metal_scrap_shovel",
            () -> new ShovelItem(RustScrapTier.INSTANCE, 1.5F, -3.0F, new Item.Properties()));
    public static final RegistryObject<Item> RUST_METAL_SCRAP_HOE = ITEMS.register("rust_metal_scrap_hoe",
            () -> new HoeItem(RustScrapTier.INSTANCE, -1, -2.0F, new Item.Properties()));
    public static final RegistryObject<Item> RUST_METAL_SCRAP_SWORD = ITEMS.register("rust_metal_scrap_sword",
            () -> new SwordItem(RustScrapTier.INSTANCE, 3, -2.4F, new Item.Properties()));

    public static final RegistryObject<Item> RUST_METAL_SCRAP_HELMET =
            registerRustScrapArmor("rust_metal_scrap_helmet", ArmorItem.Type.HELMET);
    public static final RegistryObject<Item> RUST_METAL_SCRAP_CHESTPLATE =
            registerRustScrapArmor("rust_metal_scrap_chestplate", ArmorItem.Type.CHESTPLATE);
    public static final RegistryObject<Item> RUST_METAL_SCRAP_LEGGINGS =
            registerRustScrapArmor("rust_metal_scrap_leggings", ArmorItem.Type.LEGGINGS);
    public static final RegistryObject<Item> RUST_METAL_SCRAP_BOOTS =
            registerRustScrapArmor("rust_metal_scrap_boots", ArmorItem.Type.BOOTS);

    public static final RegistryObject<Item> TEST_BATTERY = ITEMS.register("test_battery", TestBatteryItem::new);
    public static final RegistryObject<Item> SLIME_BALL_YELLOW = ITEMS.register("slime_ball_yellow",
            () -> new Item(new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(2)
                    .saturationMod(0.1F)
                    .effect(() -> new MobEffectInstance(MobEffects.CONFUSION, 100, 0), 1.0F)
                    .build())));
    public static final RegistryObject<Item> YELLOW_SLIME_SPAWN_EGG = ITEMS.register("yellow_slime_spawn_egg",
            () -> new ForgeSpawnEggItem(ModEntities.YELLOW_SLIME, 0xD4A723, 0xFFF080, new Item.Properties()));
    // CreativeModeTabs assigns tabs through displayItems; 1.20.1 has no .tab().

    private static RegistryObject<Item> registerRustScrapArmor(String name, ArmorItem.Type type) {
        return ITEMS.register(name, () -> new ArmorItem(RustScrapArmorMaterial.INSTANCE, type, new Item.Properties()));
    }

    private static final class RustScrapTier {
        private static final Tier INSTANCE = TierSortingRegistry.registerTier(
                new ForgeTier(2, Tiers.STONE.getUses(), (Tiers.STONE.getSpeed() + Tiers.IRON.getSpeed()) / 2.0F,
                        Tiers.STONE.getAttackDamageBonus(), Tiers.STONE.getEnchantmentValue(),
                        BlockTags.create(new ResourceLocation(Backrooms.MOD_ID, "needs_rust_metal_scrap_tool")),
                        () -> Ingredient.of(RUST_METAL_SCRAP.get())),
                new ResourceLocation(Backrooms.MOD_ID, "rust_metal_scrap"),
                List.of(Tiers.IRON), List.of(Tiers.DIAMOND));
    }

    // Attach the deferred register to the event bus.
    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}

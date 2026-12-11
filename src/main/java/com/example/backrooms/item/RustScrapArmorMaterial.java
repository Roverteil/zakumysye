package com.example.backrooms.item;

import com.example.backrooms.Backrooms;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.crafting.Ingredient;

enum RustScrapArmorMaterial implements ArmorMaterial {
    INSTANCE;

    private static final ArmorMaterial CHAINMAIL = ArmorMaterials.CHAIN;

    @Override
    public int getDurabilityForType(ArmorItem.Type type) {
        return CHAINMAIL.getDurabilityForType(type);
    }

    @Override
    public int getDefenseForType(ArmorItem.Type type) {
        return type == ArmorItem.Type.BOOTS ? 2 : CHAINMAIL.getDefenseForType(type);
    }

    @Override
    public int getEnchantmentValue() {
        return CHAINMAIL.getEnchantmentValue();
    }

    @Override
    public SoundEvent getEquipSound() {
        return CHAINMAIL.getEquipSound();
    }

    @Override
    public Ingredient getRepairIngredient() {
        return Ingredient.of(Items.RUST_METAL_SCRAP.get());
    }

    @Override
    public String getName() {
        return Backrooms.MOD_ID + ":rust_metal_scrap";
    }

    @Override
    public float getToughness() {
        return CHAINMAIL.getToughness();
    }

    @Override
    public float getKnockbackResistance() {
        return CHAINMAIL.getKnockbackResistance();
    }
}

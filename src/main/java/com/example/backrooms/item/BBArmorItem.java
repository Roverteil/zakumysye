package com.example.backrooms.item;

import com.example.backrooms.client.bbmodel.armor.BBArmorItemExtensions;
import java.util.Objects;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.fml.loading.FMLEnvironment;

public class BBArmorItem extends ArmorItem {
    private final ResourceLocation armorModelId;
    @Nullable
    private final ResourceLocation emissiveMask;

    public BBArmorItem(ArmorMaterial material, Type type, Properties properties, ResourceLocation armorModelId) {
        this(material, type, properties, armorModelId, null);
    }

    public BBArmorItem(ArmorMaterial material, Type type, Properties properties, ResourceLocation armorModelId,
                       @Nullable ResourceLocation emissiveMask) {
        super(material, type, properties);
        this.armorModelId = Objects.requireNonNull(armorModelId);
        this.emissiveMask = emissiveMask;
    }

    public final ResourceLocation armorModelId() {
        return armorModelId;
    }

    @Nullable
    public final ResourceLocation emissiveMask() {
        return emissiveMask;
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        Client.initialize(this, consumer);
    }

    @Nullable
    @Override
    public String getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, @Nullable String type) {
        return FMLEnvironment.dist == Dist.CLIENT ? Client.texture(stack, slot, type) : null;
    }

    private static final class Client {
        static void initialize(BBArmorItem item, Consumer<IClientItemExtensions> consumer) {
            // Forge calls initializeClient during Item construction, before our resource IDs are assigned.
            consumer.accept(new BBArmorItemExtensions(item::armorModelId, item::emissiveMask));
        }

        @Nullable
        static String texture(ItemStack stack, EquipmentSlot slot, @Nullable String type) {
            return BBArmorItemExtensions.armorTexture(stack, slot, type);
        }
    }
}

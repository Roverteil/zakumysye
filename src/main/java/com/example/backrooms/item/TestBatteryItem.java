package com.example.backrooms.item;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public final class TestBatteryItem extends Item {
    public static final int CAPACITY = 1000;
    private static final String ENERGY = "Energy";

    public TestBatteryItem() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public ICapabilityProvider initCapabilities(ItemStack stack, @Nullable CompoundTag nbt) {
        return new ICapabilityProvider() {
            private final LazyOptional<IEnergyStorage> energy = LazyOptional.of(() -> storage(stack));

            @Override
            public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
                return cap == ForgeCapabilities.ENERGY ? energy.cast() : LazyOptional.empty();
            }
        };
    }

    static IEnergyStorage storage(ItemStack stack) {
        return new IEnergyStorage() {
            @Override
            public int receiveEnergy(int amount, boolean simulate) {
                int stored = charge(stack);
                int received = Mth.clamp(amount, 0, CAPACITY - stored);
                if (!simulate && received > 0) stack.getOrCreateTag().putInt(ENERGY, stored + received);
                return received;
            }

            @Override
            public int extractEnergy(int amount, boolean simulate) {
                int stored = charge(stack);
                int extracted = Mth.clamp(amount, 0, stored);
                if (!simulate && extracted > 0) stack.getOrCreateTag().putInt(ENERGY, stored - extracted);
                return extracted;
            }

            @Override public int getEnergyStored() { return charge(stack); }
            @Override public int getMaxEnergyStored() { return CAPACITY; }
            @Override public boolean canExtract() { return true; }
            @Override public boolean canReceive() { return true; }
        };
    }

    private static int charge(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag == null || !tag.contains(ENERGY) ? CAPACITY : Mth.clamp(tag.getInt(ENERGY), 0, CAPACITY);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.backrooms.test_battery.charge", charge(stack), CAPACITY));
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return charge(stack) < CAPACITY;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13F * charge(stack) / CAPACITY);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0xF5C94A;
    }
}

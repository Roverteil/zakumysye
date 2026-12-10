package com.example.backrooms.item;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class TestBatteryRegression {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        var stack = new ItemStack(Items.REDSTONE);
        var energy = TestBatteryItem.storage(stack);
        assert energy.getEnergyStored() == 1000 && energy.getMaxEnergyStored() == 1000;
        assert energy.extractEnergy(2, true) == 2 && energy.getEnergyStored() == 1000;
        assert energy.extractEnergy(2, false) == 2 && energy.getEnergyStored() == 998;
        assert TestBatteryItem.storage(stack.copy()).getEnergyStored() == 998;
        var reloaded = ItemStack.of(stack.save(new CompoundTag()));
        assert TestBatteryItem.storage(reloaded).getEnergyStored() == 998;
        assert energy.extractEnergy(1000, false) == 998 && energy.getEnergyStored() == 0;
        assert energy.receiveEnergy(1001, false) == 1000 && energy.getEnergyStored() == 1000;
    }
}

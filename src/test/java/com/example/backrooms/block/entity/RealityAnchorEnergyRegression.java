package com.example.backrooms.block.entity;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.energy.EnergyStorage;

import static com.example.backrooms.block.entity.RealityAnchorInventory.INPUT;
import static com.example.backrooms.block.entity.RealityAnchorInventory.OUTPUT;

public final class RealityAnchorEnergyRegression {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        var energy = new EnergyStorage(1000, 1000, 1000, 1000);
        var inventory = new RealityAnchorInventory(() -> {}, stack -> stack.is(Items.REDSTONE) ? energy : null);
        var hopper = inventory.automation();
        var stone = new ItemStack(Items.STONE, 2);
        assert hopper.insertItem(OUTPUT, stone, false).getCount() == 2;
        assert hopper.insertItem(INPUT, stone, true).getCount() == 1;
        assert inventory.getStackInSlot(INPUT).isEmpty();
        assert hopper.insertItem(INPUT, stone, false).getCount() == 1;
        assert hopper.extractItem(INPUT, 1, false).isEmpty();
        assert inventory.tick(0) && !inventory.tick(1);
        assert inventory.getStackInSlot(INPUT).is(Items.STONE) && inventory.getStackInSlot(OUTPUT).isEmpty();
        inventory.extractItem(INPUT, 1, false);

        var battery = new ItemStack(Items.REDSTONE);
        assert energy.getEnergyStored() == 1000 && energy.getMaxEnergyStored() == 1000;
        assert hopper.insertItem(INPUT, battery, false).isEmpty();
        assert inventory.canSupply(2) && energy.getEnergyStored() == 1000;
        assert inventory.tick(0) && energy.getEnergyStored() == 1000;
        assert inventory.tick(1) && energy.getEnergyStored() == 999;
        assert inventory.tick(2) && energy.getEnergyStored() == 997;

        inventory.setStackInSlot(OUTPUT, new ItemStack(Items.STONE));
        energy.extractEnergy(996, false);
        assert !inventory.tick(1) && energy.getEnergyStored() == 0;
        assert inventory.getStackInSlot(INPUT) == battery : "A blocked output must not delete the depleted battery";
        assert hopper.extractItem(OUTPUT, 1, false).is(Items.STONE);
        assert inventory.tick(0);
        assert inventory.getStackInSlot(INPUT).isEmpty() && hopper.extractItem(OUTPUT, 1, false) == battery;
    }
}

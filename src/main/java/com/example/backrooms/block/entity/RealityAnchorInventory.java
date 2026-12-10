package com.example.backrooms.block.entity;

import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;

import java.util.function.Function;

public final class RealityAnchorInventory extends ItemStackHandler {
    public static final int INPUT = 0;
    public static final int OUTPUT = 1;
    public static final int SIZE = 2;

    private final Runnable changed;
    private final Function<ItemStack, IEnergyStorage> energyLookup;
    private final IItemHandler automation = new IItemHandler() {
        @Override public int getSlots() { return SIZE; }
        @Override public ItemStack getStackInSlot(int slot) { return RealityAnchorInventory.this.getStackInSlot(slot); }
        @Override public int getSlotLimit(int slot) { return RealityAnchorInventory.this.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return slot == INPUT; }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return slot == INPUT ? RealityAnchorInventory.this.insertItem(slot, stack, simulate) : stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot == OUTPUT ? RealityAnchorInventory.this.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
    };

    public RealityAnchorInventory(Runnable changed) {
        this(changed, stack -> stack.getCapability(ForgeCapabilities.ENERGY).orElse(null));
    }

    RealityAnchorInventory(Runnable changed, Function<ItemStack, IEnergyStorage> energyLookup) {
        super(SIZE);
        this.changed = changed;
        this.energyLookup = energyLookup;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return slot == INPUT;
    }

    @Override
    public int getSlotLimit(int slot) {
        return slot == INPUT ? 1 : super.getSlotLimit(slot);
    }

    @Override
    protected void onContentsChanged(int slot) {
        changed.run();
    }

    public IItemHandler automation() {
        return automation;
    }

    public boolean canSupply(int cost) {
        IEnergyStorage energy = energy();
        return energy != null && energy.canExtract() && energy.extractEnergy(cost, true) >= cost;
    }

    public boolean tick(int cost) {
        IEnergyStorage energy = energy();
        if (energy == null) return cost == 0;
        int extracted = cost > 0 && energy.canExtract() ? energy.extractEnergy(cost, false) : 0;
        if (extracted > 0) onContentsChanged(INPUT);
        boolean depleted = energy.getEnergyStored() <= 0;
        if (depleted) ejectDepleted();
        return cost == 0 || extracted >= cost && !depleted;
    }

    private IEnergyStorage energy() {
        ItemStack input = getStackInSlot(INPUT);
        return input.isEmpty() ? null : energyLookup.apply(input);
    }

    private void ejectDepleted() {
        ItemStack input = getStackInSlot(INPUT);
        ItemStack output = getStackInSlot(OUTPUT);
        if (output.isEmpty()) {
            setStackInSlot(OUTPUT, input);
        } else if (output.getCount() + input.getCount() <= Math.min(getSlotLimit(OUTPUT), output.getMaxStackSize())
                && ItemHandlerHelper.canItemStacksStack(output, input)) {
            ItemStack merged = output.copy();
            merged.grow(input.getCount());
            setStackInSlot(OUTPUT, merged);
        } else {
            return;
        }
        setStackInSlot(INPUT, ItemStack.EMPTY);
    }
}

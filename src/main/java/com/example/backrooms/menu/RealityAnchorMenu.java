package com.example.backrooms.menu;

import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.block.entity.RealityAnchorInventory;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.SlotItemHandler;
import org.jetbrains.annotations.Nullable;

public final class RealityAnchorMenu extends AbstractContainerMenu {
    private final BlockPos pos;
    @Nullable private final RealityAnchorBlockEntity serverAnchor;

    public RealityAnchorMenu(int id, Inventory playerInventory, FriendlyByteBuf buffer) {
        this(id, playerInventory, buffer.readBlockPos(), null, new RealityAnchorInventory(() -> {}));
    }

    public RealityAnchorMenu(int id, Inventory playerInventory, RealityAnchorBlockEntity anchor) {
        this(id, playerInventory, anchor.getBlockPos(), anchor, anchor.inventory());
    }

    private RealityAnchorMenu(int id, Inventory playerInventory, BlockPos pos,
                              @Nullable RealityAnchorBlockEntity anchor, IItemHandler items) {
        super(ModMenus.REALITY_ANCHOR.get(), id);
        this.pos = pos;
        this.serverAnchor = anchor;
        addSlot(new SlotItemHandler(items, RealityAnchorInventory.INPUT, 32, 109) {
            @Override
            public int getMaxStackSize(ItemStack stack) {
                return getMaxStackSize();
            }
        });
        addSlot(new SlotItemHandler(items, RealityAnchorInventory.OUTPUT, 55, 109));
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInventory, 9 + row * 9 + col, 36 + col * 18, 137 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInventory, col, 36 + col * 18, 195));
        }
    }

    public BlockPos anchorPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        return serverAnchor == null || !serverAnchor.isRemoved()
                && player.level() == serverAnchor.getLevel()
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64
                && player.level().getBlockEntity(pos) == serverAnchor;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        return serverAnchor != null && !player.isSpectator() && stillValid(player) && serverAnchor.toggle(id);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index < RealityAnchorInventory.SIZE) {
            if (!moveItemStackTo(stack, RealityAnchorInventory.SIZE, slots.size(), true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, RealityAnchorInventory.INPUT, RealityAnchorInventory.INPUT + 1, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.set(stack);
        slot.onTake(player, stack);
        return original;
    }
}

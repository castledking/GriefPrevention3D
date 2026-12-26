package com.griefprevention.fixture;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;

/** Unregistered test tile with its own storage, outside all vanilla inventory Mixins. */
final class MachineInventory extends BlockEntity implements Inventory
{
    private final SimpleInventory slots = new SimpleInventory("machine", false, 1);
    boolean accessed;

    MachineInventory(BlockEntity column)
    {
        setWorld(column.getWorld());
        x = column.x;
        y = 113;
        z = column.z;
    }

    public ItemStack getItem(int slot)
    {
        accessed = true;
        return slots.getItem(slot);
    }

    public void setItem(int slot, ItemStack item)
    {
        accessed = true;
        slots.setItem(slot, item);
    }

    public int getSize() { return slots.getSize(); }
    public ItemStack removeItem(int slot, int amount) { return slots.removeItem(slot, amount); }
    public ItemStack removeItemQuietly(int slot) { return slots.removeItemQuietly(slot); }
    public String getInventoryName() { return slots.getInventoryName(); }
    public boolean hasCustomName() { return false; }
    public int getMaxStackSize() { return slots.getMaxStackSize(); }
    public void markDirty() {}
    public boolean isValid(PlayerEntity player) { return true; }
    public void onOpen() {}
    public void onClose() {}
    public boolean isItemAllowed(int slot, ItemStack item) { return true; }
}

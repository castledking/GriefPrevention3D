package com.griefprevention.historical.mixin;

import com.griefprevention.historical.InventoryReferences;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.DispenserBlockEntity;
import net.minecraft.block.entity.FurnaceBlockEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

// Each private field has a different name in the remapped game.
@Mixin(ChestBlockEntity.class)
abstract class ChestStorageMixin implements InventoryReferences.Storage
{
    @Shadow private ItemStack[] inventory;

    @Override
    public void gp3d$detach(Set<ItemStack> exposed) { InventoryReferences.detach(inventory, exposed); }
}

@Mixin(DispenserBlockEntity.class)
abstract class DispenserStorageMixin implements InventoryReferences.Storage
{
    @Shadow private ItemStack[] inventory;

    @Override
    public void gp3d$detach(Set<ItemStack> exposed) { InventoryReferences.detach(inventory, exposed); }
}

@Mixin(FurnaceBlockEntity.class)
abstract class FurnaceStorageMixin implements InventoryReferences.Storage
{
    @Shadow private ItemStack[] inventory;

    @Override
    public void gp3d$detach(Set<ItemStack> exposed) { InventoryReferences.detach(inventory, exposed); }
}

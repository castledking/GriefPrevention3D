package com.griefprevention.historical.mixin;

import com.griefprevention.historical.InventoryReferences;
import net.minecraft.block.entity.BrewingStandBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

// Each private field has a different name in the remapped game.
@Mixin(BrewingStandBlockEntity.class)
abstract class BrewingStandStorageMixin implements InventoryReferences.Storage
{
    @Shadow private ItemStack[] inventory;

    @Override
    public void gp3d$detach(Set<ItemStack> exposed) { InventoryReferences.detach(inventory, exposed); }
}

@Mixin(HopperBlockEntity.class)
abstract class HopperStorageMixin implements InventoryReferences.Storage
{
    @Shadow private ItemStack[] inventory;

    @Override
    public void gp3d$detach(Set<ItemStack> exposed) { InventoryReferences.detach(inventory, exposed); }
}

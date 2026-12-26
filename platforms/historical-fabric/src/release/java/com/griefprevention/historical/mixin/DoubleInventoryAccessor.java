package com.griefprevention.historical.mixin;

import net.minecraft.inventory.DoubleInventory;
import net.minecraft.inventory.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DoubleInventory.class)
public interface DoubleInventoryAccessor
{
    @Accessor("inventory1") Inventory gp3d$first();
    @Accessor("inventory2") Inventory gp3d$second();
}

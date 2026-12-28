package com.griefprevention.historical.mixin;

import com.griefprevention.historical.Game;
import com.griefprevention.historical.InventoryReferences;
import net.minecraft.block.entity.BrewingStandBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.entity.vehicle.InventoryMinecartEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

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

@Mixin(InventoryMinecartEntity.class)
abstract class MinecartStorageMixin implements InventoryReferences.Storage
{
    @Shadow private ItemStack[] items;
    @Unique private Object gp3d$key;

    @Override
    public Object gp3d$storageKey()
    {
        // Entity.equals and hashCode use the network ID, not the inventory instance.
        if (gp3d$key == null) gp3d$key = new Object();
        return gp3d$key;
    }

    @Override
    public boolean gp3d$accessible()
    {
        InventoryMinecartEntity cart = (InventoryMinecartEntity) (Object) this;
        return !cart.removed && cart.world != null && Game.accessible(cart);
    }

    @Override
    public void gp3d$detach(Set<ItemStack> exposed) { InventoryReferences.detach(items, exposed); }
}

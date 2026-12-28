package com.griefprevention.historical.mixin;

import com.griefprevention.historical.Game;
import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.entity.BrewingStandBlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.DispenserBlockEntity;
import net.minecraft.block.entity.FurnaceBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.entity.vehicle.InventoryMinecartEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Also protect inventories acquired before the current tick.
@Mixin({ChestBlockEntity.class, DispenserBlockEntity.class, FurnaceBlockEntity.class,
        BrewingStandBlockEntity.class, HopperBlockEntity.class, InventoryMinecartEntity.class})
abstract class InventoryMixin
{
    @Inject(method = {"getItem(I)Lnet/minecraft/item/ItemStack;", "removeItem(II)Lnet/minecraft/item/ItemStack;",
            "removeItemQuietly(I)Lnet/minecraft/item/ItemStack;"},
            at = @At("HEAD"), cancellable = true, require = 3)
    private void gp3d$read(CallbackInfoReturnable<ItemStack> ci)
    {
        if (!Game.inventory((Inventory) (Object) this)) ci.setReturnValue(null);
    }

    @Inject(method = "getItem(I)Lnet/minecraft/item/ItemStack;", at = @At("RETURN"))
    private void gp3d$readStack(CallbackInfoReturnable<ItemStack> ci)
    {
        MachineAccess.shared(this, ci.getReturnValue());
    }

    @Inject(method = "setItem(ILnet/minecraft/item/ItemStack;)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$write(int slot, ItemStack item, CallbackInfo ci)
    {
        if (!Game.inventory((Inventory) (Object) this)) ci.cancel();
        else MachineAccess.shared(this, item);
    }
}

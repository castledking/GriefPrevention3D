package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.inventory.Hopper;
import net.minecraft.inventory.Inventory;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
abstract class HopperMixin
{
    @Inject(method = "pullItem(Lnet/minecraft/inventory/Hopper;)Z", at = @At("HEAD"), cancellable = true)
    private static void gp3d$pull(Hopper hopper, CallbackInfoReturnable<Boolean> ci)
    {
        if (!HistoricalServer.transfer(hopper.getWorld(), (int) Math.floor(hopper.getX()),
                (int) Math.floor(hopper.getY()), (int) Math.floor(hopper.getZ()), 1)) ci.setReturnValue(false);
    }

    // The lookup box can touch a chest minecart whose centre is over the border.
    @Inject(method = "getInventoryAt(Lnet/minecraft/world/World;DDD)Lnet/minecraft/inventory/Inventory;",
            at = @At("RETURN"), cancellable = true)
    private static void gp3d$inventory(World world, double x, double y, double z, CallbackInfoReturnable<Inventory> ci)
    {
        Inventory target = ci.getReturnValue();
        if (target instanceof Entity && !HistoricalServer.sameClaim(world, x, y, z, (Entity) target))
            ci.setReturnValue(null);
    }

    // Hopper minecarts also collect nearby loose items without calling pullItem.
    @Inject(method = "pickUpItem(Lnet/minecraft/inventory/Inventory;Lnet/minecraft/entity/ItemEntity;)Z",
            at = @At("HEAD"), cancellable = true)
    private static void gp3d$item(Inventory inventory, ItemEntity item, CallbackInfoReturnable<Boolean> ci)
    {
        if (item == null || !(inventory instanceof Hopper)) return;
        Hopper hopper = (Hopper) inventory;
        if (!HistoricalServer.sameClaim(hopper.getWorld(), hopper.getX(), hopper.getY(), hopper.getZ(), item))
            ci.setReturnValue(false);
    }

    @Inject(method = "pushItem()Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$push(CallbackInfoReturnable<Boolean> ci)
    {
        HopperBlockEntity hopper = (HopperBlockEntity) (Object) this;
        if (!HistoricalServer.transfer(hopper.getWorld(), hopper.x, hopper.y, hopper.z,
                hopper.getBlockMetadata() & 7)) ci.setReturnValue(false);
    }
}

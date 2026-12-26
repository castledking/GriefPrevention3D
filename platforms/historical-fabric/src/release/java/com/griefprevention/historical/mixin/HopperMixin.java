package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.inventory.Hopper;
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

    @Inject(method = "pushItem()Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$push(CallbackInfoReturnable<Boolean> ci)
    {
        HopperBlockEntity hopper = (HopperBlockEntity) (Object) this;
        if (!HistoricalServer.transfer(hopper.getWorld(), hopper.x, hopper.y, hopper.z,
                hopper.getBlockMetadata() & 7)) ci.setReturnValue(false);
    }
}

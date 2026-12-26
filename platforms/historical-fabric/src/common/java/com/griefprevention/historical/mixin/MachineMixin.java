package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
abstract class MachineMixin
{
    @Redirect(method = "tickEntities()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/entity/BlockEntity;tick()V"))
    private void gp3d$tick(BlockEntity tile)
    {
        MachineAccess.tick((World) (Object) this, tile);
    }

    @Inject(method = "getBlockEntity(III)Lnet/minecraft/block/entity/BlockEntity;", at = @At("HEAD"), cancellable = true)
    private void gp3d$lookup(int x, int y, int z, CallbackInfoReturnable<BlockEntity> ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.setReturnValue(null);
    }

    @Inject(method = "setBlockEntity(IIILnet/minecraft/block/entity/BlockEntity;)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$set(int x, int y, int z, BlockEntity tile, CallbackInfo ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.cancel();
    }

    @Inject(method = "removeBlockEntity(III)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$remove(int x, int y, int z, CallbackInfo ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.cancel();
    }
}

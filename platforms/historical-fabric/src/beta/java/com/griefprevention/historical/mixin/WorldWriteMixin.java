package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
abstract class WorldWriteMixin
{
    @Inject(method = "setBlockWithMetadataQuietly(IIIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$block(int x, int y, int z, int id, int data, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.setReturnValue(false);
    }

    @Inject(method = "setBlockQuietly(IIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$id(int x, int y, int z, int id, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.setReturnValue(false);
    }

    @Inject(method = "setBlockMetadataQuietly(IIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$metadata(int x, int y, int z, int data, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.setReturnValue(false);
    }
}

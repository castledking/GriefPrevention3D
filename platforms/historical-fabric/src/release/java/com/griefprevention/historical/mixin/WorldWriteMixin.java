package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.Block;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
abstract class WorldWriteMixin
{
    @Inject(method = "setBlockWithMetadata(IIILnet/minecraft/block/Block;II)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$block(int x, int y, int z, Block block, int data, int flags, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.setReturnValue(false);
    }

    @Inject(method = "setBlockMetadata(IIIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$metadata(int x, int y, int z, int data, int flags, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.setReturnValue(false);
    }

    @Inject(method = "breakBlock(IIIZ)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$break(int x, int y, int z, boolean drops, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((World) (Object) this, x, y, z)) ci.setReturnValue(false);
    }
}

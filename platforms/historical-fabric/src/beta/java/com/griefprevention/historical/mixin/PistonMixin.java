package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.PistonBaseBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PistonBaseBlock.class)
abstract class PistonMixin
{
    // Beta writes the extended bit before queuing a block event. Refuse the transition
    // here too, to avoid leaving the base extended with no piston head.
    @Inject(method = "checkExtended(Lnet/minecraft/world/World;III)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$check(World world, int x, int y, int z, CallbackInfo ci)
    {
        int state = world.getBlockMetadata(x, y, z);
        if (!HistoricalServer.piston(world, x, y, z, PistonBaseBlock.isExtended(state) ? 1 : 0,
                PistonBaseBlock.getFacing(state))) ci.cancel();
    }

    @Inject(method = "doEvent(Lnet/minecraft/world/World;IIIII)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$move(World world, int x, int y, int z, int action, int face, CallbackInfo ci)
    {
        if (!HistoricalServer.piston(world, x, y, z, action, face)) ci.cancel();
    }
}

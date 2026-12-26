package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.PistonBaseBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PistonBaseBlock.class)
abstract class PistonMixin
{
    @Inject(method = "doEvent(Lnet/minecraft/world/World;IIIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$move(World world, int x, int y, int z, int action, int face, CallbackInfoReturnable<Boolean> ci)
    {
        if (!HistoricalServer.piston(world, x, y, z, action, face)) ci.setReturnValue(false);
    }
}

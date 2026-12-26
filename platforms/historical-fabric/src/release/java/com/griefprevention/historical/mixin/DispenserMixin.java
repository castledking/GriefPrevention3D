package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.DropperBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({DispenserBlock.class, DropperBlock.class})
abstract class DispenserMixin
{
    @Inject(method = "dispense(Lnet/minecraft/world/World;III)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$dispense(World world, int x, int y, int z, CallbackInfo ci)
    {
        if (!HistoricalServer.transfer(world, x, y, z, world.getBlockMetadata(x, y, z) & 7)) ci.cancel();
    }
}

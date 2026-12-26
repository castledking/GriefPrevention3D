package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.DispenserBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Random;

@Mixin(DispenserBlock.class)
abstract class DispenserMixin
{
    @Inject(method = "dispense(Lnet/minecraft/world/World;IIILjava/util/Random;)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$dispense(World world, int x, int y, int z, Random random, CallbackInfo ci)
    {
        if (!HistoricalServer.transfer(world, x, y, z, world.getBlockMetadata(x, y, z) & 7)) ci.cancel();
    }
}

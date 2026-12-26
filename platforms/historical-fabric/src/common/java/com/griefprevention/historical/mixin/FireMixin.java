package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.FireBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Random;

@Mixin(FireBlock.class)
abstract class FireMixin
{
    @Inject(method = "burnNeighbor(Lnet/minecraft/world/World;IIIILjava/util/Random;I)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$burn(World world, int x, int y, int z, int chance, Random random, int age, CallbackInfo ci)
    {
        if (HistoricalServer.claimed(world, x, y, z)) ci.cancel();
    }

    @Inject(method = "getSpreadChance(Lnet/minecraft/world/World;III)I", at = @At("HEAD"), cancellable = true)
    private void gp3d$ignite(World world, int x, int y, int z, CallbackInfoReturnable<Integer> ci)
    {
        if (HistoricalServer.claimed(world, x, y, z)) ci.setReturnValue(0);
    }
}

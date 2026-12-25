package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LavaFluid.class)
abstract class LavaFluidMixin
{
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$keepLavaFromIgniting(CallbackInfo callback, @Local(argsOnly = true) Level level)
    {
        if (level instanceof ServerLevel && !FabricWorldProtection.mayLavaIgnite((ServerLevel) level))
        {
            callback.cancel();
        }
    }
}

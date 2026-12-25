package com.griefprevention.fabric.mixin.before1_16;

import com.griefprevention.fabric.FabricWorldProtection;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrownEnderpearl.class)
abstract class ThrownEnderpearlMixin
{
    @Inject(method = "onHit", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$keepPearlsOutOfClaims(HitResult hit, CallbackInfo callback)
    {
        ThrownEnderpearl pearl = (ThrownEnderpearl) (Object) this;
        if (!FabricWorldProtection.mayPearlLand((Projectile) pearl, hit))
        {
            pearl.remove();
            callback.cancel();
        }
    }
}

package com.griefprevention.fabric.mixin.before1_17;

import com.griefprevention.fabric.FabricWorldProtection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FishingHook.class)
abstract class FishingHookMixin
{
    @Shadow
    private Entity hookedIn;

    @Inject(method = "pullEntity", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$keepClaimedEntitiesHooked(CallbackInfo callback)
    {
        if (!FabricWorldProtection.mayReelIn(((FishingHook) (Object) this).getPlayerOwner(), this.hookedIn))
        {
            callback.cancel();
        }
    }
}

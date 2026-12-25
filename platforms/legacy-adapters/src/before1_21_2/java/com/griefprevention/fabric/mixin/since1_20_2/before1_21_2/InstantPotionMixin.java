package com.griefprevention.fabric.mixin.since1_20_2.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.effect.HealOrHarmMobEffect")
abstract class InstantPotionMixin
{
    @Shadow @Final private boolean isHarm;

    @Inject(method = "applyInstantenousEffect", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$instant(
            Entity direct, Entity indirect, LivingEntity target, int amplifier, double intensity, CallbackInfo callback)
    {
        if (this.isHarm != target.isInvertedHealAndHarm()
                && !FabricWorldProtection.mayApplyInstantHarm(
                target, ((EntityAccessor) target).griefPrevention$getLevel(), direct == null ? indirect : direct))
        {
            callback.cancel();
        }
    }
}

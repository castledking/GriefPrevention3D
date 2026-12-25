package com.griefprevention.fabric.mixin.before1_20_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One class did every effect's work, and asked itself which it was. */
@Mixin(MobEffect.class)
abstract class InstantPotionMixin
{
    @Inject(method = "applyInstantenousEffect", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$instant(
            Entity direct, Entity indirect, LivingEntity target, int amplifier, double intensity, CallbackInfo callback)
    {
        Object self = this;
        boolean harm = self == MobEffects.INSTANT_DAMAGE;
        if ((harm || self == MobEffects.INSTANT_HEALTH)
                && harm != target.isInvertedHealAndHarm()
                && !FabricWorldProtection.mayApplyInstantHarm(
                target, ((EntityAccessor) target).griefPrevention$getLevel(), direct == null ? indirect : direct))
        {
            callback.cancel();
        }
    }
}

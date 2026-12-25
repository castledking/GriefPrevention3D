package com.griefprevention.fabric.mixin.before1_17;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** See LivingEntityPotionMixin, which does this for the clouds potions leave. */
@Mixin(AbstractThrownPotion.class)
abstract class SplashPotionMixin
{
    @WrapOperation(method = "applySplash", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"))
    private boolean griefPrevention$protectPotionEffects(
            LivingEntity target, MobEffectInstance effect, Operation<Boolean> original)
    {
        return FabricWorldProtection.mayApplyPotionEffect(
                target, ((EntityAccessor) target).griefPrevention$getLevel(), (Entity) (Object) this, effect)
                && original.call(target, effect);
    }
}

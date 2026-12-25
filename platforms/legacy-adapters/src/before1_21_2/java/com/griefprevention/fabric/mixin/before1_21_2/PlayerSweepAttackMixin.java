package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The push that comes before the hurt is in SweepKnockbackMixin, whose target changed more often. */
@Mixin(Player.class)
abstract class PlayerSweepAttackMixin
{
    @WrapOperation(
            method = "attack",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;hurtClient(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean griefPrevention$protectSweptEntities(
            LivingEntity swept,
            DamageSource source,
            float amount,
            Operation<Boolean> original)
    {
        return FabricWorldProtection.mayDamage(swept, ((EntityAccessor) swept).griefPrevention$getLevel(), source)
                && original.call(swept, source, amount);
    }
}

package com.griefprevention.fabric.mixin.since1_17.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A swept entity is knocked back before it is hurt; the attack's own target passes. */
@Mixin(Player.class)
abstract class SweepKnockbackMixin
{
    @WrapOperation(
            method = "attack",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V"))
    private void griefPrevention$keepSweptEntitiesInPlace(
            LivingEntity pushed, double strength, double x, double z, Operation<Void> original)
    {
        if (FabricWorldProtection.mayAttack(pushed, ((EntityAccessor) pushed).griefPrevention$getLevel(),
                (Player) (Object) this))
        {
            original.call(pushed, strength, x, z);
        }
    }
}

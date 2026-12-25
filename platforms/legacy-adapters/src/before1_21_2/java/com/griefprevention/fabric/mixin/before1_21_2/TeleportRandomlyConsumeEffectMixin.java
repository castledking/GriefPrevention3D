package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ChorusFruitItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only chorus fruit teleported its eater, before foods had effects of their own. */
@Mixin(ChorusFruitItem.class)
abstract class TeleportRandomlyConsumeEffectMixin
{
    @WrapOperation(
            method = "finishUsingItem",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;randomTeleport(DDDZ)Z"))
    private boolean griefPrevention$keepChorusOutOfClaims(
            LivingEntity entity,
            double x,
            double y,
            double z,
            boolean particles,
            Operation<Boolean> original)
    {
        double fromX = entity.getX();
        double fromY = entity.getY();
        double fromZ = entity.getZ();
        return original.call(entity, x, y, z, particles)
                && FabricWorldProtection.mayChorusLand(entity, fromX, fromY, fromZ);
    }
}

package com.griefprevention.fabric.mixin.since1_21.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Paintings, item frames and leash knots. */
@Mixin(BlockAttachedEntity.class)
abstract class BlockAttachedEntityMixin
{
    @Inject(method = "hurtClient", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$damage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> result)
    {
        Entity target = (Entity) (Object) this;
        if (!FabricWorldProtection.mayDamage(target, ((EntityAccessor) target).griefPrevention$getLevel(), source))
        {
            result.setReturnValue(false);
        }
    }
}

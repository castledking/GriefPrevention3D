package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.mixin.ItemEntityAccessor;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemEntity.class)
abstract class ProtectedItemDamageMixin
{
    @Inject(method = "hurtClient", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$protectDrops(CallbackInfoReturnable<Boolean> result)
    {
        if (((ItemEntityAccessor) this).griefPrevention$getTarget() != null)
        {
            result.setReturnValue(false);
        }
    }
}

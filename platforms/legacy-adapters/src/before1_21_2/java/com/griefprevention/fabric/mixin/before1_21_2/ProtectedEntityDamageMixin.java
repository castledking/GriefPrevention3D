package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The method is {@code hurt} on these releases; 1.21.11 calls what became of it {@code hurtClient}. */
@Mixin({Entity.class, LivingEntity.class, Player.class, ArmorStand.class, ItemFrame.class, EndCrystal.class})
abstract class ProtectedEntityDamageMixin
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

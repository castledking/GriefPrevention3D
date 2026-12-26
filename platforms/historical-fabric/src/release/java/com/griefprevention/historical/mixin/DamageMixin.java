package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerEntity.class)
abstract class DamageMixin
{
    @Inject(method = "takeDamage(Lnet/minecraft/entity/damage/DamageSource;F)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$damage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> ci)
    {
        Entity attacker = source.getAttacker();
        // Instant splash damage reaches this second check. A player's own hit is never PvP.
        Entity target = (Entity) (Object) this;
        if (attacker instanceof PlayerEntity && attacker != target && !HistoricalServer.mayHit(attacker, target))
            ci.setReturnValue(false);
    }
}

package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerEntity.class)
abstract class DamageMixin
{
    @Inject(method = "takeDamage(Lnet/minecraft/entity/Entity;I)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$damage(Entity source, int amount, CallbackInfoReturnable<Boolean> ci)
    {
        Entity attacker = source instanceof ArrowEntity ? ((ArrowEntity) source).shooter : source;
        if (attacker instanceof PlayerEntity && (!HistoricalServer.pvp(attacker) || !HistoricalServer.pvp((Entity) (Object) this)))
            ci.setReturnValue(false);
    }
}

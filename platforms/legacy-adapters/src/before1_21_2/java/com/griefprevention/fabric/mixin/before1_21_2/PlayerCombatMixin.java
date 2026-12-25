package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.FabricCombatBorder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Going to another world is guarded by TravelMixin, whose target changed more often. */
@Mixin(ServerPlayer.class)
abstract class PlayerCombatMixin
{
    @Inject(method = "hurtClient", at = @At("RETURN"))
    private void griefPrevention$tag(DamageSource source, float amount, CallbackInfoReturnable<Boolean> result)
    {
        if (result.getReturnValueZ() && amount > 0 && source.getEntity() instanceof ServerPlayer)
        {
            FabricCombatBorder.hit((ServerPlayer) (Object) this, (ServerPlayer) source.getEntity());
        }
    }

    /** Teleports by commands and other mods. */
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTeleport(
            ServerLevel level, double x, double y, double z, float yaw, float pitch, CallbackInfo callback)
    {
        if (FabricCombatBorder.denyTeleport((ServerPlayer) (Object) this, level, x, y, z))
        {
            callback.cancel();
        }
    }
}

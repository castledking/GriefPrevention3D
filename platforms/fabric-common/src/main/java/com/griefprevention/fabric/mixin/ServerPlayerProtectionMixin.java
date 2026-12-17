package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.FabricCombatBorder;
import com.griefprevention.fabric.FabricMutationContext;
import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerProtectionMixin {
    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void griefPrevention$tag(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && amount > 0 && source.getEntity() instanceof ServerPlayer attacker) {
            FabricCombatBorder.hit((ServerPlayer)(Object)this, attacker);
        }
    }

    @Inject(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTransition(TeleportTransition transition, CallbackInfoReturnable<ServerPlayer> result) {
        if (FabricCombatBorder.denyTeleport((ServerPlayer)(Object)this, transition)) result.setReturnValue(null);
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTeleport(double x, double y, double z, CallbackInfo callback) {
        if (FabricCombatBorder.denyTeleport((ServerPlayer)(Object)this, x, y, z)) callback.cancel();
    }

    @WrapMethod(method = "die")
    private void griefPrevention$death(DamageSource source, Operation<Void> original) {
        FabricCombatBorder.clear((ServerPlayer)(Object)this);
        FabricMutationContext.during(new FabricMutationContext.Context(null, (ServerPlayer)(Object)this, false, false, false, true), () -> { original.call(source); return null; });
    }

    @Inject(method = "restoreFrom", at = @At("RETURN"))
    private void griefPrevention$respawn(ServerPlayer old, boolean alive, CallbackInfo ci) {
        if (!alive) FabricWorldProtection.markFreshSpawn((ServerPlayer)(Object)this);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void griefPrevention$immunity(CallbackInfo ci) {
        FabricCombatBorder.tick((ServerPlayer)(Object)this);
        FabricWorldProtection.freshImmune((ServerPlayer)(Object)this);
    }
}

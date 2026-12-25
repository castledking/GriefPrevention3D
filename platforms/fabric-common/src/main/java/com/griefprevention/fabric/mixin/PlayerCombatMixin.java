package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.FabricCombatBorder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/** The combat border: who is fighting, and trips to other worlds that would end the fight. */
@Mixin(ServerPlayer.class)
abstract class PlayerCombatMixin {
    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void griefPrevention$tag(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && amount > 0 && source.getEntity() instanceof ServerPlayer) {
            ServerPlayer attacker = (ServerPlayer) source.getEntity();
            FabricCombatBorder.hit((ServerPlayer)(Object)this, attacker);
        }
    }

    @Inject(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTransition(TeleportTransition transition, CallbackInfoReturnable<ServerPlayer> result) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        Vec3 pos = transition.position();
        Set<Relative> relative = transition.relatives();
        if (FabricCombatBorder.denyTeleport(player, transition.newLevel(),
                pos.x + (relative.contains(Relative.X) ? player.getX() : 0),
                pos.y + (relative.contains(Relative.Y) ? player.getY() : 0),
                pos.z + (relative.contains(Relative.Z) ? player.getZ() : 0))) result.setReturnValue(null);
    }
}

package com.griefprevention.fabric.mixin.since1_21.before1_21_2;

import com.griefprevention.fabric.FabricCombatBorder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class TravelMixin
{
    @Inject(method = "teleport", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTravel(TeleportTransition transition, CallbackInfoReturnable<Entity> result)
    {
        Vec3 pos = transition.position();
        if (FabricCombatBorder.denyTeleport((ServerPlayer) (Object) this, transition.newLevel(), pos.x, pos.y, pos.z))
        {
            result.setReturnValue(null);
        }
    }
}

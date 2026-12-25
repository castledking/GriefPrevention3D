package com.griefprevention.fabric.mixin.since1_19_4.before1_21_2;

import com.griefprevention.fabric.FabricCombatBorder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Relative;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/** What /tp uses. The coordinates are absolute whatever the set says. */
@Mixin(ServerPlayer.class)
abstract class RelativeTeleportMixin
{
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTeleport(
            ServerLevel level, double x, double y, double z, Set<Relative> relative, float yaw, float pitch,
            CallbackInfoReturnable<Boolean> result)
    {
        if (FabricCombatBorder.denyTeleport((ServerPlayer) (Object) this, level, x, y, z))
        {
            result.setReturnValue(false);
        }
    }
}

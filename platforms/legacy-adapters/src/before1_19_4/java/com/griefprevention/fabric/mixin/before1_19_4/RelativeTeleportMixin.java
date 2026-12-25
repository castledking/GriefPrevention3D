package com.griefprevention.fabric.mixin.before1_19_4;

import com.griefprevention.fabric.FabricCombatBorder;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.commands.TeleportCommand;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;

/** Inside one world, /tp moved the player through their connection. The coordinates are absolute whatever the set says. */
@Mixin(TeleportCommand.class)
abstract class RelativeTeleportMixin
{
    @WrapOperation(method = "performTeleport", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFFLjava/util/Set;)V"))
    private static void griefPrevention$borderTeleport(
            ServerGamePacketListenerImpl connection, double x, double y, double z, float yaw, float pitch, Set<?> relative,
            Operation<Void> original)
    {
        if (!FabricCombatBorder.denyTeleport(connection.player, x, y, z))
        {
            original.call(connection, x, y, z, yaw, pitch, relative);
        }
    }
}

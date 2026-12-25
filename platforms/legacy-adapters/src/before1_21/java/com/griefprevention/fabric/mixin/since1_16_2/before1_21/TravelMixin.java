package com.griefprevention.fabric.mixin.since1_16_2.before1_21;

import com.griefprevention.fabric.FabricCombatBorder;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The method takes the player out of the world before it looks up where they are going, so a refusal has
 * to look that up first. That can build the far portal, which is only worth it for someone fighting.
 */
@Mixin(ServerPlayer.class)
abstract class TravelMixin
{
    @Shadow
    protected abstract TeleportTransition findDimensionEntryPoint(ServerLevel level);

    @Group(name = "griefPrevention$travel", min = 1, max = 1)
    @Inject(method = "teleport(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTravel(ServerLevel level, CallbackInfoReturnable<Entity> result)
    {
        griefPrevention$guard(level, result);
    }

    /** NeoForge passes what builds the far portal along. */
    @Group(name = "griefPrevention$travel", min = 1, max = 1)
    @Inject(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;"
            + "Lnet/neoforged/neoforge/common/util/ITeleporter;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTravelNeoForge(
            CallbackInfoReturnable<Entity> result, @Local(argsOnly = true) ServerLevel level)
    {
        griefPrevention$guard(level, result);
    }

    @Unique
    private void griefPrevention$guard(ServerLevel level, CallbackInfoReturnable<Entity> result)
    {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!FabricCombatBorder.guardsTeleports(player))
        {
            return;
        }
        TeleportTransition entry = findDimensionEntryPoint(level);
        if (entry != null && FabricCombatBorder.denyTeleport(player, level, entry.pos.x, entry.pos.y, entry.pos.z))
        {
            result.setReturnValue(null);
        }
    }
}

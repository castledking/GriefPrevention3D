package com.griefprevention.fabric.mixin.before1_16;

import com.griefprevention.fabric.FabricCombatBorder;
import com.griefprevention.fabric.mixin.EntityAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.pattern.BlockPattern;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The method takes the player out of the world before it looks up where they are going, so a refusal has
 * to work that out first: the portal vanilla would find, or else the spot it would build one around.
 */
@Mixin(ServerPlayer.class)
abstract class TravelMixin
{
    @Inject(method = "teleport(Lnet/minecraft/world/level/dimension/DimensionType;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), cancellable = true)
    private void griefPrevention$borderTravel(DimensionType dimension, CallbackInfoReturnable<Entity> result)
    {
        ServerPlayer player = (ServerPlayer) (Object) this;
        Level from = ((EntityAccessor) player).griefPrevention$getLevel();
        // Leaving the End is a respawn, which no border stands in the way of.
        if (from.dimensionType().getType() == DimensionType.THE_END || !FabricCombatBorder.guardsTeleports(player))
        {
            return;
        }
        ServerLevel level = player.getServer().getLevel(dimension);
        BlockPos platform = dimension == DimensionType.THE_END ? level.getDimensionSpecificSpawn() : null;
        if (platform != null)
        {
            griefPrevention$check(player, level, new Vec3(platform.getX(), platform.getY(), platform.getZ()), result);
            return;
        }
        double scale = from.dimensionType().getType() == DimensionType.NETHER ? 8
                : dimension == DimensionType.NETHER ? 0.125 : 1;
        Vec3 arrival = new Vec3(player.getX() * scale, player.getY(), player.getZ() * scale);
        Vec3 entrance = player.getPortalEntranceOffset();
        Direction facing = player.getPortalEntranceForwards();
        BlockPattern.PortalInfo portal = entrance == null || facing == null ? null : level.getPortalForcer().findPortal(
                new BlockPos(arrival), player.getDeltaMovement(), facing, entrance.x, entrance.y, true);
        griefPrevention$check(player, level, portal == null ? arrival : portal.pos, result);
    }

    @Unique
    private static void griefPrevention$check(
            ServerPlayer player, ServerLevel level, Vec3 arrival, CallbackInfoReturnable<Entity> result)
    {
        if (FabricCombatBorder.denyTeleport(player, level, arrival.x, arrival.y, arrival.z))
        {
            result.setReturnValue(null);
        }
    }
}

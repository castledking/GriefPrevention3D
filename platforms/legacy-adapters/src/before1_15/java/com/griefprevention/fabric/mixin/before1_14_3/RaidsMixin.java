package com.griefprevention.fabric.mixin.before1_14_3;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * Blocks a raid before it is created or extended when its village claim denies build trust. A raid is
 * around the nearest village meeting point, or the player where there is none.
 */
@Mixin(Raids.class)
abstract class RaidsMixin
{
    @Inject(
            method = "createOrExtendRaid",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/raid/Raids;getOrCreateRaid("
                            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)"
                            + "Lnet/minecraft/world/entity/raid/Raid;"),
            cancellable = true)
    private void griefPrevention$requireBuildTrustForRaid(
            CallbackInfoReturnable<Raid> callback,
            @Local(argsOnly = true) ServerPlayer player,
            @Local Optional<BlockPos> raidCenter)
    {
        if (!FabricWorldProtection.mayTriggerRaid(player, raidCenter.get()))
        {
            callback.setReturnValue(null);
        }
    }
}

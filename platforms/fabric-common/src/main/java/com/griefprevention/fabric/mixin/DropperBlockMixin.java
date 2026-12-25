package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DropperBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Droppers override dispensing, so they need the same rule as dispensers. */
@Mixin(DropperBlock.class)
abstract class DropperBlockMixin
{
    // 26.4+: DropperBlock no longer overrides dispenseFrom (inherits DispenserBlock), so the
    // DispenserBlock mixin covers it. Keep this for older versions where DropperBlock overrides.
    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true, require = 0)
    private void griefPrevention$keepDispensingInsideClaims(
            CallbackInfo callback,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos)
    {
        if (!FabricWorldProtection.mayDispense(level, level.getBlockState(pos), pos))
        {
            callback.cancel();
        }
    }
}

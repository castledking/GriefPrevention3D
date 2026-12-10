package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.FabricWorldProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.4 brittle ice breaks from movement. Protect claimed brittle ice like a claim-accessed block.
 * Pseudo: class only exists on 26.4+.
 */
@Pseudo
@Mixin(targets = "net.minecraft.world.level.block.BrittleIceBlock")
abstract class BrittleIceBlockMixin
{
    @Inject(method = "stepOn", at = @At("HEAD"), cancellable = true, require = 0)
    private void griefPrevention$protectBrittleIceStep(Level level, BlockPos pos, BlockState state, Entity entity, CallbackInfo callback)
    {
        if (!FabricWorldProtection.mayBreakBrittleIce(level, pos, entity))
        {
            callback.cancel();
        }
    }

    // Fallback name in case mapping/method differs across snapshots.
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true, require = 0)
    private void griefPrevention$protectBrittleIceEntityInside(BlockState state, Level level, BlockPos pos, Entity entity, CallbackInfo callback)
    {
        if (!FabricWorldProtection.mayBreakBrittleIce(level, pos, entity))
        {
            callback.cancel();
        }
    }
}

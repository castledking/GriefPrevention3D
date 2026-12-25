package com.griefprevention.fabric.mixin.before1_19_4;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Turning to dirt did not know who was to blame, so this asks where something lands on it. */
@Mixin(FarmBlock.class)
abstract class FarmlandTrampleMixin
{
    @WrapOperation(method = "fallOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/FarmBlock;turnToDirt(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"))
    private void griefPrevention$protectCrops(
            BlockState state, Level level, BlockPos pos, Operation<Void> original, @Local(argsOnly = true) Entity entity)
    {
        if (FabricWorldProtection.mayTrample(entity, level, pos))
        {
            original.call(state, level, pos);
        }
    }
}

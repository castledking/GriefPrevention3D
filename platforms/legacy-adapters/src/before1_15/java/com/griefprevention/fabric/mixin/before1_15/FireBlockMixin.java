package com.griefprevention.fabric.mixin.before1_15;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.FabricWorldProtection.FireVerdict;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Random;

/** The shared mixin, for when random numbers came from {@link Random}. */
@Mixin(FireBlock.class)
abstract class FireBlockMixin
{
    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/FireBlock;checkBurnOut(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILjava/util/Random;I)V"))
    private void griefPrevention$protectBurningBlocks(
            FireBlock fire,
            Level level,
            BlockPos burning,
            int chance,
            Random random,
            int age,
            Operation<Void> original,
            @Local(argsOnly = true) BlockPos firePos,
            @Share("extinguish") LocalBooleanRef extinguish)
    {
        FireVerdict verdict = FabricWorldProtection.mayBurn(level, burning, firePos);
        if (verdict == FireVerdict.ALLOW)
        {
            original.call(fire, level, burning, chance, random, age);
        }
        else if (verdict == FireVerdict.DENY_AND_EXTINGUISH)
        {
            extinguish.set(true);
        }
    }

    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/FireBlock;getIgniteOdds(Lnet/minecraft/world/level/CollisionGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int griefPrevention$protectIgnitedBlocks(
            FireBlock fire,
            CollisionGetter reader,
            BlockPos target,
            Operation<Integer> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos firePos,
            @Share("extinguish") LocalBooleanRef extinguish)
    {
        int odds = original.call(fire, reader, target);
        // Most of the area around a fire cannot ignite at all; only look up claims where it could.
        if (odds <= 0)
        {
            return odds;
        }
        FireVerdict verdict = FabricWorldProtection.maySpreadFire((ServerLevel) level, firePos, target);
        if (verdict == FireVerdict.ALLOW)
        {
            return odds;
        }
        if (verdict == FireVerdict.DENY_AND_EXTINGUISH)
        {
            extinguish.set(true);
        }
        return 0;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void griefPrevention$extinguishRefusedFire(
            BlockState state,
            Level level,
            BlockPos pos,
            Random random,
            CallbackInfo callback,
            @Share("extinguish") LocalBooleanRef extinguish)
    {
        if (extinguish.get())
        {
            FabricWorldProtection.extinguish((ServerLevel) level, pos);
        }
    }
}

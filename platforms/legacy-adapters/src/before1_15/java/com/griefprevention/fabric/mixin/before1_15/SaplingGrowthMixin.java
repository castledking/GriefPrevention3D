package com.griefprevention.fabric.mixin.before1_15;

import com.griefprevention.fabric.FabricMutationContext;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Random;

@Mixin(SaplingBlock.class)
abstract class SaplingGrowthMixin {
    @WrapMethod(method = "advanceTree")
    private void griefPrevention$grow(LevelAccessor level, BlockPos pos, BlockState state, Random random, Operation<Void> original) {
        FabricMutationContext.during(new FabricMutationContext.Context(pos.immutable(), null, false, false, false, false),
                () -> { original.call(level, pos, state, random); return null; });
    }
}

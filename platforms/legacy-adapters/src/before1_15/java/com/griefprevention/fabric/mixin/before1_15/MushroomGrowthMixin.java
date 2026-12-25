package com.griefprevention.fabric.mixin.before1_15;

import com.griefprevention.fabric.FabricMutationContext;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Random;

@Mixin(MushroomBlock.class)
abstract class MushroomGrowthMixin {
    @WrapMethod(method = "growMushroom")
    private boolean griefPrevention$grow(LevelAccessor level, BlockPos pos, BlockState state, Random random, Operation<Boolean> original) {
        return FabricMutationContext.during(new FabricMutationContext.Context(pos.immutable(), null, false, false, false, false),
                () -> original.call(level, pos, state, random));
    }
}

package com.griefprevention.fabric.mixin.before1_15;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WitherBoss.class)
abstract class WitherBossDestroyMixin
{
    @WrapOperation(method = "customServerAiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean griefPrevention$mobDestroy(Level level, BlockPos pos, boolean drops, Operation<Boolean> original)
    {
        return FabricWorldProtection.mayMobDestroy(level, pos, (Entity) (Object) this) && original.call(level, pos, drops);
    }
}

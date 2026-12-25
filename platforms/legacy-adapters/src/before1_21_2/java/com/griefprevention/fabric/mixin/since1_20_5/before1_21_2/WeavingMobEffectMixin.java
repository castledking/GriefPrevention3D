package com.griefprevention.fabric.mixin.since1_20_5.before1_21_2;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The effect took the level from the dying entity, and placed its webs in any kind of level. */
@Mixin(targets = "net.minecraft.world.effect.WeavingMobEffect")
abstract class WeavingMobEffectMixin
{
    @Unique
    private final ThreadLocal<LivingEntity> griefPrevention$weavingSource = new ThreadLocal<>();

    @WrapMethod(method = "onMobRemoved")
    private void griefPrevention$rememberDyingEntity(
            LivingEntity entity, int amplifier, Entity.RemovalReason reason, Operation<Void> original)
    {
        LivingEntity previous = griefPrevention$weavingSource.get();
        griefPrevention$weavingSource.set(entity);
        try
        {
            original.call(entity, amplifier, reason);
        }
        finally
        {
            if (previous == null) griefPrevention$weavingSource.remove();
            else griefPrevention$weavingSource.set(previous);
        }
    }

    @WrapOperation(method = "spawnCobwebsRandomlyAround", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean griefPrevention$protectEachWeb(
            Level level, BlockPos pos, BlockState state, int flags, Operation<Boolean> original)
    {
        return (!(level instanceof ServerLevel) || FabricWorldProtection.mayPlaceWeavingWeb(
                (ServerLevel) level, pos, griefPrevention$weavingSource.get()))
                && original.call(level, pos, state, flags);
    }
}

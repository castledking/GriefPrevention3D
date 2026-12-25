package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.FabricExplosionProtection;
import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/** One method chose the blocks and hurt the entities; another destroyed the blocks afterwards. */
@Mixin(Explosion.class)
abstract class ServerExplosionMixin
{
    @Shadow @Final private Level level;
    @Shadow @Final private @Nullable Entity source;
    @Shadow @Final private Explosion.BlockInteraction blockInteraction;

    @Shadow
    public abstract List<BlockPos> getToBlow();

    @WrapOperation(
            method = "explode",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;hurtClient(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean griefPrevention$protectClaimedEntities(
            Entity entity,
            DamageSource damageSource,
            float amount,
            Operation<Boolean> original)
    {
        return (!(this.level instanceof ServerLevel)
                || FabricWorldProtection.mayExplosionDamage((ServerLevel) this.level, entity))
                && original.call(entity, damageSource, amount);
    }

    @Inject(method = "explode", at = @At("RETURN"))
    private void griefPrevention$filterAffectedBlocks(CallbackInfo callback)
    {
        if (this.level instanceof ServerLevel)
        {
            List<BlockPos> affected = getToBlow();
            List<BlockPos> allowed = FabricExplosionProtection.filterAffectedBlocks(
                    (ServerLevel) this.level, this.source, this.blockInteraction, new ArrayList<>(affected));
            affected.clear();
            affected.addAll(allowed);
        }
    }
}

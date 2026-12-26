package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.projectile.EggEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EggEntity.class)
abstract class EggMixin
{
    @Shadow private MobEntity thrower;

    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;addEntity(Lnet/minecraft/entity/Entity;)Z"))
    private boolean gp3d$hatch(World world, Entity chick)
    {
        return HistoricalServer.hatch(thrower, world, chick);
    }
}

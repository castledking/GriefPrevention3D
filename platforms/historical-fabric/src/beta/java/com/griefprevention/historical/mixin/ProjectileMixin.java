package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.EggEntity;
import net.minecraft.entity.projectile.FireballEntity;
import net.minecraft.entity.projectile.SnowballEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({EggEntity.class, SnowballEntity.class, FireballEntity.class})
abstract class ProjectileMixin
{
    // Zero damage still breaks paintings. Vanilla passes the thrower for all three.
    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;takeDamage(Lnet/minecraft/entity/Entity;I)Z"))
    private boolean gp3d$impact(Entity target, Entity shooter, int amount)
    {
        return HistoricalServer.mayHit(shooter, target) && target.takeDamage(shooter, amount);
    }
}

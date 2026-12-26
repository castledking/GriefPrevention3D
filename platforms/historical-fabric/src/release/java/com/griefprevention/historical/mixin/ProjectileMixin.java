package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.projectile.EggEntity;
import net.minecraft.entity.projectile.SnowballEntity;
import net.minecraft.entity.projectile.ThrownEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({EggEntity.class, SnowballEntity.class})
abstract class ProjectileMixin
{
    @Redirect(method = "onCollision(Lnet/minecraft/world/HitResult;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;takeDamage(Lnet/minecraft/entity/damage/DamageSource;F)Z"))
    private boolean gp3d$impact(Entity target, DamageSource damage, float amount)
    {
        Entity shooter = ((ThrownEntity) (Object) this).getThrower();
        return HistoricalServer.mayHit(shooter, target) && target.takeDamage(damage, amount);
    }
}

package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.projectile.FireballEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.SmallFireballEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({FireballEntity.class, SmallFireballEntity.class})
abstract class FireballMixin
{
    @Redirect(method = "onHit(Lnet/minecraft/world/HitResult;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;takeDamage(Lnet/minecraft/entity/damage/DamageSource;F)Z"))
    private boolean gp3d$impact(Entity target, DamageSource damage, float amount)
    {
        Entity shooter = ((ProjectileEntity) (Object) this).shooter;
        return HistoricalServer.mayHit(shooter, target) && target.takeDamage(damage, amount);
    }
}

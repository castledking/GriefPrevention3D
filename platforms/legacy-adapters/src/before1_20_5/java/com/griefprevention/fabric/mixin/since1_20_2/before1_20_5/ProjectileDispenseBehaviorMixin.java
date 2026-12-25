package com.griefprevention.fabric.mixin.since1_20_2.before1_20_5;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.ProjectileDispenseBehavior;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ProjectileDispenseBehavior.class)
abstract class ProjectileDispenseBehaviorMixin
{
    @ModifyExpressionValue(method = "execute", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/dispenser/ProjectileDispenseBehavior;getProjectile(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/Position;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/projectile/Projectile;"))
    private Projectile griefPrevention$rememberDispenser(Projectile projectile, @Local(argsOnly = true) BlockSource source)
    {
        FabricWorldProtection.rememberDispensedProjectile(projectile, source.level(), source.pos());
        return projectile;
    }
}

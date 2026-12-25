package com.griefprevention.fabric.mixin.before1_16;

import com.griefprevention.fabric.FabricPotionSources;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(AbstractThrownPotion.class)
abstract class AbstractThrownPotionMixin
{
    @WrapMethod(method = "onHit")
    private void griefPrevention$carryDispenserOrigin(HitResult hit, Operation<Void> original)
    {
        FabricPotionSources.duringImpact(this, () -> original.call(hit));
    }
}

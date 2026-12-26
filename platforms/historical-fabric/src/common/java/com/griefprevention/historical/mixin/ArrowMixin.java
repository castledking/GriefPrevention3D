package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.world.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ArrowEntity.class)
abstract class ArrowMixin
{
    // Both versions choose the nearest collision, then replace the block raycast with
    // an entity hit. Check here before 1.7.10 sets the target on fire or applies damage.
    @ModifyVariable(method = "tick()V", at = @At("STORE"), ordinal = 0)
    private HitResult gp3d$hit(HitResult hit)
    {
        if (hit == null || hit.entity == null) return hit;
        ArrowEntity arrow = (ArrowEntity) (Object) this;
        if (HistoricalServer.mayHit(arrow.shooter, hit.entity)) return hit;
        arrow.remove();
        return null;
    }
}

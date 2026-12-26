package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.world.World;
import net.minecraft.world.explosion.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Explosion.class)
abstract class ExplosionFireMixin
{
    @Shadow private World world;

    // Beta copies the affected positions for fire in phase one, before damageBlocks.
    @Inject(method = "damageEntities()V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/explosion/Explosion;damagedBlocks:Ljava/util/Set;", ordinal = 1))
    private void gp3d$filterFire(CallbackInfo ci)
    {
        if (((Explosion) (Object) this).createFire) HistoricalServer.filter((Explosion) (Object) this, world);
    }
}

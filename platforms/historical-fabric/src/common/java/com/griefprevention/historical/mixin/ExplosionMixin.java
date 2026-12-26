package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;
import net.minecraft.world.explosion.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(Explosion.class)
abstract class ExplosionMixin
{
    @Shadow private World world;

    @Redirect(method = "damageEntities()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;getEntities(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/Box;)Ljava/util/List;"))
    private List<Entity> gp3d$exposed(World level, Entity source, Box area)
    {
        List<Entity> exposed = new ArrayList<>();
        for (Object entry : level.getEntities(source, area))
        {
            Entity entity = (Entity) entry;
            if (HistoricalServer.exposedToExplosion(entity)) exposed.add(entity);
        }
        return exposed;
    }

    @Inject(method = "damageBlocks(Z)V", at = @At("HEAD"))
    private void gp3d$filter(boolean particles, CallbackInfo ci)
    {
        HistoricalServer.filter((Explosion) (Object) this, world);
    }
}

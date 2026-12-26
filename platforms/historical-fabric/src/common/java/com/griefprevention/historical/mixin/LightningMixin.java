package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.FireBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.global.LightningBoltEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LightningBoltEntity.class)
abstract class LightningMixin
{
    // Check each destination. The strike, nearby sparks and later flashes can span claims.
    @Redirect(method = {"<init>(Lnet/minecraft/world/World;DDD)V", "tick()V"}, require = 3,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/FireBlock;canBePlaced(Lnet/minecraft/world/World;III)Z"))
    private boolean gp3d$ignite(FireBlock fire, World world, int x, int y, int z)
    {
        return !HistoricalServer.claimed(world, x, y, z) && fire.canBePlaced(world, x, y, z);
    }

    // Pigs are replaced outright. A damage check alone would miss the conversion.
    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;struckByLightning(Lnet/minecraft/entity/global/LightningBoltEntity;)V"))
    private void gp3d$strike(Entity entity, LightningBoltEntity bolt)
    {
        if (HistoricalServer.mayHit(bolt, entity)) entity.struckByLightning(bolt);
    }
}

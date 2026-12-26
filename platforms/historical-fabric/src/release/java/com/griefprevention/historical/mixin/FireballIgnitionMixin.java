package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.SmallFireballEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SmallFireballEntity.class)
abstract class FireballIgnitionMixin
{
    @Redirect(method = "onHit(Lnet/minecraft/world/HitResult;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;setBlock(IIILnet/minecraft/block/Block;)Z"))
    private boolean gp3d$ignite(World world, int x, int y, int z, Block fire)
    {
        Entity shooter = ((SmallFireballEntity) (Object) this).shooter;
        return HistoricalServer.mayBuild(shooter, world, x, y, z) && world.setBlock(x, y, z, fire);
    }
}

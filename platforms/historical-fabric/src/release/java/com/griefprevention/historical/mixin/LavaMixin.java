package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.Block;
import net.minecraft.block.LiquidSourceBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LiquidSourceBlock.class)
abstract class LavaMixin
{
    // Stationary lava ignites air directly, without running a fire spread tick.
    @Redirect(method = "tick(Lnet/minecraft/world/World;IIILjava/util/Random;)V", require = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;setBlock(IIILnet/minecraft/block/Block;)Z"))
    private boolean gp3d$ignite(World world, int x, int y, int z, Block fire)
    {
        return !HistoricalServer.claimed(world, x, y, z) && world.setBlock(x, y, z, fire);
    }
}

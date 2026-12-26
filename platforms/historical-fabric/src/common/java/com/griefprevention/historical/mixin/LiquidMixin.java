package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.FlowingLiquidBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Random;

@Mixin(FlowingLiquidBlock.class)
abstract class LiquidMixin
{
    @Shadow private boolean canSpreadTo(World world, int x, int y, int z) { throw new AssertionError(); }
    @Shadow private void spreadTo(World world, int x, int y, int z, int depth) { throw new AssertionError(); }

    // Beta mutates the block below directly. Both versions check canSpreadTo first.
    @Redirect(method = "tick(Lnet/minecraft/world/World;IIILjava/util/Random;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/FlowingLiquidBlock;canSpreadTo(Lnet/minecraft/world/World;III)Z"))
    private boolean gp3d$down(FlowingLiquidBlock liquid, World level, int tx, int ty, int tz,
                               World world, int x, int y, int z, Random random)
    {
        return HistoricalServer.canFlow(world, x, y, z, tx, ty, tz)
                && canSpreadTo(level, tx, ty, tz);
    }

    @Redirect(method = "tick(Lnet/minecraft/world/World;IIILjava/util/Random;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/block/FlowingLiquidBlock;spreadTo(Lnet/minecraft/world/World;IIII)V"))
    private void gp3d$spread(FlowingLiquidBlock liquid, World level, int tx, int ty, int tz, int depth,
                             World world, int x, int y, int z, Random random)
    {
        if (HistoricalServer.canFlow(world, x, y, z, tx, ty, tz))
            spreadTo(level, tx, ty, tz, depth);
    }
}

package com.griefprevention.historical.mixin;

import com.griefprevention.historical.Game;
import com.griefprevention.historical.HistoricalServer;
import net.minecraft.block.PistonBaseBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PistonBaseBlock.class)
abstract class PistonPowerMixin
{
    // Vanilla clears the extended bit before queuing retraction. Beta also sets it
    // before an extension. Block the state change and recheck when the event fires.
    @Inject(method = "checkExtended(Lnet/minecraft/world/World;III)V",
            at = @At(value = "INVOKE", target = Game.PISTON_WRITE), cancellable = true)
    private void gp3d$power(World world, int x, int y, int z, CallbackInfo ci)
    {
        int state = world.getBlockMetadata(x, y, z);
        if (!HistoricalServer.piston(world, x, y, z, PistonBaseBlock.isExtended(state) ? 1 : 0,
                PistonBaseBlock.getFacing(state))) ci.cancel();
    }
}

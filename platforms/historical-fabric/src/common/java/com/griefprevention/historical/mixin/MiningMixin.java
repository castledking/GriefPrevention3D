package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.server.ServerPlayerInteractionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerInteractionManager.class)
abstract class MiningMixin
{
    @Inject(method = "startMiningBlock(IIII)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$start(int x, int y, int z, int face, CallbackInfo ci)
    {
        if (!HistoricalServer.mayMine(((ServerPlayerInteractionManager) (Object) this).player, x, y, z)) ci.cancel();
    }

    @Inject(method = "tryMineBlock(III)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$break(int x, int y, int z, CallbackInfoReturnable<Boolean> ci)
    {
        if (!HistoricalServer.mayMine(((ServerPlayerInteractionManager) (Object) this).player, x, y, z))
            ci.setReturnValue(false);
    }
}

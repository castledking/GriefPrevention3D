package com.griefprevention.historical.mixin;

import com.griefprevention.historical.Game;
import com.griefprevention.historical.HistoricalServer;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.network.handler.ServerPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
abstract class WindowMixin
{
    @Shadow private ServerPlayerEntity player;

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void gp3d$movingWindow(CallbackInfo ci)
    {
        HistoricalServer.checkMovingWindow(player);
    }

    // A cart can move after the last tick check, before the server processes a slot transfer.
    @Inject(method = Game.CLICK_SLOT, at = @At("HEAD"), cancellable = true)
    private void gp3d$slot(CallbackInfo ci)
    {
        if (!HistoricalServer.recheckWindow(player)) ci.cancel();
    }
}

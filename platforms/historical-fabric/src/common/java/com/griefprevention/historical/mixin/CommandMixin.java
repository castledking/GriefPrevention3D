package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.network.handler.ServerPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
abstract class CommandMixin
{
    @Shadow private ServerPlayerEntity player;

    @Inject(method = "runCommand(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$command(String command, CallbackInfo ci)
    {
        if (HistoricalServer.command(player, command)) ci.cancel();
    }
}

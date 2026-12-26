package com.griefprevention.historical.mixin;

import com.griefprevention.historical.Game;
import com.griefprevention.historical.HistoricalServer;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;

@Mixin(MinecraftServer.class)
abstract class ServerMixin
{
    @Inject(method = Game.LOAD_WORLD, at = @At("HEAD"))
    private void gp3d$start(CallbackInfo ci) throws IOException
    {
        HistoricalServer.start((MinecraftServer) (Object) this);
    }
}

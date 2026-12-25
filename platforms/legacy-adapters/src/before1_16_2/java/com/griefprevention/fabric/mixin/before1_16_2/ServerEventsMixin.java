package com.griefprevention.fabric.mixin.before1_16_2;

import com.griefprevention.fabric.legacy.before1_16_2.ServerHook;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A server ticks for the first time once its worlds are loaded and it is open to players. */
@Mixin(MinecraftServer.class)
abstract class ServerEventsMixin
{
    @Unique
    private boolean griefPrevention$started;

    @Inject(method = "tickServer", at = @At("HEAD"))
    private void griefPrevention$start(CallbackInfo callback)
    {
        if (!this.griefPrevention$started)
        {
            this.griefPrevention$started = true;
            ServerHook.tell(ServerHook.STARTED, (MinecraftServer) (Object) this);
        }
    }

    @Inject(method = "tickServer", at = @At("TAIL"))
    private void griefPrevention$tick(CallbackInfo callback)
    {
        ServerHook.tell(ServerHook.TICKED, (MinecraftServer) (Object) this);
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void griefPrevention$stopping(CallbackInfo callback)
    {
        ServerHook.tell(ServerHook.STOPPING, (MinecraftServer) (Object) this);
    }

    @Inject(method = "stopServer", at = @At("TAIL"))
    private void griefPrevention$stopped(CallbackInfo callback)
    {
        ServerHook.tell(ServerHook.STOPPED, (MinecraftServer) (Object) this);
    }
}

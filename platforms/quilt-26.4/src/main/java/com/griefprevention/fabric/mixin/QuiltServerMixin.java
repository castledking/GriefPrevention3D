package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.QuiltPlatform;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class QuiltServerMixin
{
    @ModifyExpressionValue(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;initServer()Z"))
    private boolean gp3d$start(boolean ready)
    {
        if (ready) QuiltPlatform.current().started.fire(listener -> listener.accept((MinecraftServer) (Object) this));
        return ready;
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void gp3d$stopping(CallbackInfo ci)
    {
        QuiltPlatform.current().stopping.fire(listener -> listener.accept((MinecraftServer) (Object) this));
    }

    @Inject(method = "stopServer", at = @At("RETURN"))
    private void gp3d$stopped(CallbackInfo ci)
    {
        QuiltPlatform.current().stopped.fire(listener -> listener.accept((MinecraftServer) (Object) this));
    }

    @Inject(method = "tickServer", at = @At("RETURN"))
    private void gp3d$tick(CallbackInfo ci)
    {
        QuiltPlatform.current().ticks.fire(listener -> listener.accept((MinecraftServer) (Object) this));
    }
}

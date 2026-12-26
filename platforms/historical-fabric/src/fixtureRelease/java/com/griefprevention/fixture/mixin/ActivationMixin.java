package com.griefprevention.fixture.mixin;

import com.griefprevention.fixture.ActivationProbe;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
abstract class ActivationMixin
{
    @Inject(method = "channelActive(Lio/netty/channel/ChannelHandlerContext;)V", at = @At("HEAD"), remap = false)
    private void gp3dTest$activate(CallbackInfo ci) throws InterruptedException
    {
        if (Boolean.getBoolean("gp3d.delayReleaseActivation")) ActivationProbe.pause();
    }
}

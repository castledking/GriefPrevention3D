package com.griefprevention.fixture.mixin;

import com.griefprevention.fixture.ActivationProbe;
import net.minecraft.server.network.ConnectionListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ConnectionListener.class)
abstract class NetworkTickMixin
{
    @Inject(method = "tick()V", at = @At("TAIL"))
    private void gp3dTest$tick(CallbackInfo ci)
    {
        ActivationProbe.tick();
    }
}

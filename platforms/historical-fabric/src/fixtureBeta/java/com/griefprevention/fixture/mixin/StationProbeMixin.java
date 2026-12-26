package com.griefprevention.fixture.mixin;

import com.griefprevention.fixture.BetaClient;
import net.minecraft.server.PlayerManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerManager.class)
abstract class StationProbeMixin
{
    @Unique private boolean gp3dTest$started;

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void gp3dTest$probe(CallbackInfo ci)
    {
        if (gp3dTest$started || !Boolean.getBoolean("gp3d.integrationTest")) return;
        gp3dTest$started = true;
        String port = System.getProperty("gp3d.stationPort");
        if (port != null) BetaClient.startStationProbe(port, System.getProperty("gp3d.stationAttempt"));
    }
}

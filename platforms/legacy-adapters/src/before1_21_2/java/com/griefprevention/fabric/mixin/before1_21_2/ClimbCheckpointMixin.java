package com.griefprevention.fabric.mixin.before1_21_2;

import com.griefprevention.fabric.FabricBlockPlaceClimbProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The overload every teleport ends in; the shared mixin only sees the one without the set. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ClimbCheckpointMixin
{
    @Shadow
    public ServerPlayer player;

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void griefPrevention$clearClimbingCheckpoint(CallbackInfo callback)
    {
        FabricBlockPlaceClimbProtection.clear(this.player);
    }
}

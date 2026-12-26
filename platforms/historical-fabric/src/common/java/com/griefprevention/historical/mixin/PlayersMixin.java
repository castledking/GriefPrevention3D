package com.griefprevention.historical.mixin;

import com.griefprevention.historical.Game;
import com.griefprevention.historical.HistoricalServer;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerManager.class)
abstract class PlayersMixin
{
    @Inject(method = "add(Lnet/minecraft/server/entity/living/player/ServerPlayerEntity;)V", at = @At("RETURN"))
    private void gp3d$join(ServerPlayerEntity player, CallbackInfo ci)
    {
        HistoricalServer.join(player);
    }

    @Inject(method = "remove(Lnet/minecraft/server/entity/living/player/ServerPlayerEntity;)V", at = @At("HEAD"))
    private void gp3d$quit(ServerPlayerEntity player, CallbackInfo ci)
    {
        HistoricalServer.quit(player);
    }

    @Inject(method = Game.RESPAWN, at = @At("RETURN"))
    private void gp3d$respawn(CallbackInfoReturnable<ServerPlayerEntity> ci)
    {
        HistoricalServer.join(ci.getReturnValue());
    }

    // A second operator can restore the role before the next tick. Revoke temporary
    // access at the native removal too, while the permission check observes the loss.
    @Inject(method = Game.REMOVE_OP, at = @At("RETURN"))
    private void gp3d$deop(CallbackInfo ci)
    {
        HistoricalServer.recheckStaffAccess();
    }

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void gp3d$tick(CallbackInfo ci)
    {
        HistoricalServer.tick((PlayerManager) (Object) this);
    }
}

package com.griefprevention.fabric.mixin.before1_16_2;

import com.griefprevention.fabric.legacy.before1_16_2.ServerHook;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class PlayerListMixin
{
    @Shadow @Final private MinecraftServer server;

    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    private void griefPrevention$join(CallbackInfo callback, @Local(argsOnly = true) ServerPlayer player)
    {
        ServerHook.tell(ServerHook.JOINED, player, this.server);
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void griefPrevention$leave(CallbackInfo callback, @Local(argsOnly = true) ServerPlayer player)
    {
        ServerHook.tell(ServerHook.LEFT, player, this.server);
    }
}

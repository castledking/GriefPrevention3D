package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.QuiltPlatform;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class QuiltPlayersMixin
{
    @Shadow @Final private MinecraftServer server;

    @Inject(method = "placeNewPlayer", at = @At("RETURN"))
    private void gp3d$join(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci)
    {
        QuiltPlatform.current().joins.fire(listener -> listener.accept(player, server));
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void gp3d$leave(ServerPlayer player, CallbackInfo ci)
    {
        QuiltPlatform.current().disconnects.fire(listener -> listener.accept(player, server));
    }

    @Inject(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V", at = @At("RETURN"))
    private void gp3d$chat(PlayerChatMessage message, ServerPlayer sender, ChatType.Bound type, CallbackInfo ci)
    {
        String raw = message.signedContent();
        String text = raw == null || raw.isEmpty() ? message.decoratedContent().getString() : raw;
        QuiltPlatform.current().chat.fire(listener -> listener.accept(sender, text));
    }
}

package com.griefprevention.fabric.mixin.before1_19_1;

import com.griefprevention.fabric.legacy.ChatHook;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ChatMixin
{
    @Shadow @Final private MinecraftServer server;
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleChat(Lnet/minecraft/network/protocol/game/ServerboundChatPacket;)V", at = @At("RETURN"))
    private void griefPrevention$chat(ServerboundChatPacket packet, CallbackInfo callback)
    {
        ChatHook.said(this.server, this.player, packet.getMessage());
    }
}

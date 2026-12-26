package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.PlayerHandActionPacket;
import net.minecraft.network.packet.SelectSlotPacket;
import net.minecraft.network.packet.PlayerInteractEntityPacket;
import net.minecraft.network.packet.SignUpdatePacket;
import net.minecraft.network.packet.PlayerUsePacket;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.network.handler.ServerPlayNetworkHandler;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
abstract class EntityMixin
{
    @Shadow private ServerPlayerEntity player;

    @Inject(method = "handleSelectSlot(Lnet/minecraft/network/packet/SelectSlotPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$scroll(SelectSlotPacket packet, CallbackInfo ci)
    {
        // Protocol 14 has no server-to-client slot correction. Keep the two hotbars in sync.
        if (HistoricalServer.scroll(player, packet.slot) && (packet.slot < 0 || packet.slot > 8)) ci.cancel();
    }

    @Inject(method = "handlePlayerHandAction(Lnet/minecraft/network/packet/PlayerHandActionPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$cancel(PlayerHandActionPacket packet, CallbackInfo ci)
    {
        int action = packet.action;
        if ((action == 0 || action == 4) && HistoricalServer.cancelScrollInteraction(player)) ci.cancel();
    }

    @Inject(method = "handlePlayerUse(Lnet/minecraft/network/packet/PlayerUsePacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$tool(PlayerUsePacket packet, CallbackInfo ci)
    {
        if (HistoricalServer.tool(player, packet.x, packet.y, packet.z, packet.face)) ci.cancel();
    }

    @Inject(method = "handleInteractEntity(Lnet/minecraft/network/packet/PlayerInteractEntityPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$interact(PlayerInteractEntityPacket packet, CallbackInfo ci)
    {
        if (HistoricalServer.cancelScrollInteraction(player))
        {
            ci.cancel();
            return;
        }
        Entity target = ((ServerWorld) player.world).getEntity(packet.targetId);
        if (!HistoricalServer.mayInteract(player, target)) ci.cancel();
    }

    @Inject(method = "handleSignBlockEntityUpdate(Lnet/minecraft/network/packet/SignUpdatePacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$sign(SignUpdatePacket packet, CallbackInfo ci)
    {
        if (!HistoricalServer.mayMine(player, packet.x, packet.y, packet.z)) ci.cancel();
    }
}

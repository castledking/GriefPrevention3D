package com.griefprevention.historical.mixin;

import com.griefprevention.historical.HistoricalServer;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.c2s.play.PlayerHandActionC2SPacket;
import net.minecraft.network.packet.c2s.play.SelectSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.SelectSlotS2CPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.SignUpdateC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerUseC2SPacket;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.server.network.handler.ServerPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayNetworkHandler.class)
abstract class EntityMixin
{
    @Shadow private ServerPlayerEntity player;

    @Inject(method = "handleSelectSlot(Lnet/minecraft/network/packet/c2s/play/SelectSlotC2SPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$scroll(SelectSlotC2SPacket packet, CallbackInfo ci)
    {
        if (HistoricalServer.scroll(player, packet.getSlot()))
        {
            player.networkHandler.sendPacket(new SelectSlotS2CPacket(player.inventory.selectedSlot));
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerHandAction(Lnet/minecraft/network/packet/c2s/play/PlayerHandActionC2SPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$cancel(PlayerHandActionC2SPacket packet, CallbackInfo ci)
    {
        int action = packet.getAction();
        if ((action == 0 || action == 3 || action == 4) && HistoricalServer.cancelScrollInteraction(player)) ci.cancel();
    }

    @Inject(method = "handlePlayerUse(Lnet/minecraft/network/packet/c2s/play/PlayerUseC2SPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$tool(PlayerUseC2SPacket packet, CallbackInfo ci)
    {
        if (HistoricalServer.tool(player, packet.getX(), packet.getY(), packet.getZ(), packet.getFace())) ci.cancel();
    }

    @Inject(method = "handleInteractEntity(Lnet/minecraft/network/packet/c2s/play/PlayerInteractEntityC2SPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$interact(PlayerInteractEntityC2SPacket packet, CallbackInfo ci)
    {
        if (HistoricalServer.cancelScrollInteraction(player))
        {
            ci.cancel();
            return;
        }
        Entity target = packet.getInteractTarget(player.world);
        if (!HistoricalServer.mayInteract(player, target)) ci.cancel();
    }

    @Inject(method = "handleSignUpdate(Lnet/minecraft/network/packet/c2s/play/SignUpdateC2SPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void gp3d$sign(SignUpdateC2SPacket packet, CallbackInfo ci)
    {
        if (!HistoricalServer.mayMine(player, packet.getX(), packet.getY(), packet.getZ())) ci.cancel();
    }
}

package com.griefprevention.fabric.mixin.before1_16_4;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The network handler writes the text if this is who placed the sign, and tells the sender off if not. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class SignBlockEntityMixin
{
    @Shadow
    public ServerPlayer player;

    @ModifyExpressionValue(method = "handleSignUpdate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/SignBlockEntity;getPlayerWhoMayEdit()Lnet/minecraft/world/entity/player/Player;"))
    private Player griefPrevention$checkSignEditor(
            Player editor, @Local(argsOnly = true) ServerboundSignUpdatePacket packet)
    {
        BlockPos pos = packet.getPos();
        return editor == this.player && !FabricWorldProtection.mayEditSign(
                this.player, ((EntityAccessor) this.player).griefPrevention$getLevel(), pos) ? null : editor;
    }
}

package com.griefprevention.fabric.mixin.since1_17.before1_20;

import com.griefprevention.fabric.FabricWorldProtection;
import com.griefprevention.fabric.mixin.EntityAccessor;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The network handler wrote the text itself, right after checking who placed the sign. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class SignBlockEntityMixin
{
    @Shadow
    public ServerPlayer player;

    @Inject(method = "updateSignText", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$checkSignEditor(
            CallbackInfo callback, @Local(argsOnly = true) ServerboundSignUpdatePacket packet)
    {
        Level level = ((EntityAccessor) this.player).griefPrevention$getLevel();
        BlockPos pos = packet.getPos();
        BlockEntity sign = level.hasChunkAt(pos) ? level.getBlockEntity(pos) : null;
        if (sign instanceof SignBlockEntity
                && this.player.getUUID().equals(((SignBlockEntity) sign).getPlayerWhoMayEdit())
                && !FabricWorldProtection.mayEditSign(this.player, level, pos))
        {
            ((SignBlockEntity) sign).setAllowedPlayerEditor(null);
            callback.cancel();
        }
    }
}

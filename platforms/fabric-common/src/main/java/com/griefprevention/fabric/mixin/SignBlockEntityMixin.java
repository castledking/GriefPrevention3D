package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.FabricWorldProtection;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SignBlockEntity.class)
abstract class SignBlockEntityMixin
{
    @Inject(method = "updateSignText", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$checkSignEditor(CallbackInfo ci, @Local(argsOnly = true) Player player)
    {
        SignBlockEntity sign = (SignBlockEntity) (Object) this;
        if (player.getUUID().equals(sign.getPlayerWhoMayEdit()) && !sign.isWaxed()
                && !FabricWorldProtection.mayEditSign(player, sign.getLevel(), sign.getBlockPos()))
        {
            sign.setAllowedPlayerEditor(null);
            ci.cancel();
        }
    }
}

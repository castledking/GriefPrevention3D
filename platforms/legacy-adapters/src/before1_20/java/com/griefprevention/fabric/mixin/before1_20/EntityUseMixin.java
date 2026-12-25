package com.griefprevention.fabric.mixin.before1_20;

import com.griefprevention.fabric.legacy.before1_20.EntityUse;
import com.griefprevention.fabric.mixin.EntityAccessor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** @see EntityUse */
@Mixin(Player.class)
abstract class EntityUseMixin
{
    @Inject(method = "interactOn", at = @At("HEAD"), cancellable = true)
    private void griefPrevention$askAgain(
            Entity entity, InteractionHand hand, CallbackInfoReturnable<InteractionResult> callback)
    {
        if (!((Object) this instanceof ServerPlayer))
        {
            return;
        }
        ServerPlayer player = (ServerPlayer) (Object) this;
        InteractionResult result = EntityUse.ask(player, ((EntityAccessor) player).griefPrevention$getLevel(), hand, entity);
        if (result != InteractionResult.PASS)
        {
            callback.setReturnValue(result);
        }
    }
}

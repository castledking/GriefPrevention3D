package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.QuiltPlatform;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hook validated game actions on the server thread, after vanilla's reach and target checks. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class QuiltEntityMixin
{
    @WrapOperation(method = "handleAttack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;attack(Lnet/minecraft/world/entity/Entity;)V"))
    private void gp3d$attack(ServerPlayer player, Entity target, Operation<Void> original)
    {
        InteractionResult result = QuiltPlatform.current().attackEntity.interact(listener ->
                listener.onAttackEntity(player, player.level(), InteractionHand.MAIN_HAND, target, null));
        if (result == InteractionResult.PASS) original.call(player, target);
    }

    @WrapOperation(method = "handleInteract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;interactOn(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult gp3d$interact(ServerPlayer player, Entity target, InteractionHand hand, Vec3 point,
                                           Operation<InteractionResult> original)
    {
        EntityHitResult hit = new EntityHitResult(target, point);
        InteractionResult result = QuiltPlatform.current().useEntity.interact(listener ->
                listener.onUseEntity(player, player.level(), hand, target, hit));
        return result == InteractionResult.PASS ? original.call(player, target, hand, point) : result;
    }
}

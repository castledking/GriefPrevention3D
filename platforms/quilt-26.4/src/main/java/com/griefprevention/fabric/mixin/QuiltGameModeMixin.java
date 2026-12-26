package com.griefprevention.fabric.mixin;

import com.griefprevention.fabric.QuiltPlatform;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class QuiltGameModeMixin
{
    @Shadow @Final protected ServerPlayer player;
    @Shadow protected ServerLevel level;

    @WrapMethod(method = "destroyBlock")
    private boolean gp3d$break(BlockPos pos, Operation<Boolean> original)
    {
        QuiltPlatform hooks = QuiltPlatform.current();
        BlockState state = level.getBlockState(pos);
        BlockEntity tile = level.getBlockEntity(pos);
        boolean allowed = hooks.before.allow(listener -> listener.allowBlockBreak(level, player, pos, state, tile));
        boolean broken = allowed && original.call(pos);
        if (!allowed) player.connection.send(new ClientboundBlockUpdatePacket(pos, state));
        (broken ? hooks.after : hooks.canceled).fire(listener -> listener.onBlockBreak(level, player, pos, state, tile));
        return broken;
    }

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
    private void gp3d$hit(BlockPos pos, Action action, Direction face, int height, int sequence, CallbackInfo ci)
    {
        if (action != Action.START_DESTROY_BLOCK || !player.isWithinBlockInteractionRange(pos, 1.0)) return;
        InteractionResult result = QuiltPlatform.current().attackBlock.interact(listener ->
                listener.onAttackBlock(player, level, InteractionHand.MAIN_HAND, pos, face));
        if (result != InteractionResult.PASS)
        {
            player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
            ci.cancel();
        }
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void gp3d$useBlock(ServerPlayer player, Level world, ItemStack stack, InteractionHand hand,
                               BlockHitResult hit, CallbackInfoReturnable<InteractionResult> ci)
    {
        InteractionResult result = QuiltPlatform.current().useBlock.interact(listener ->
                listener.onUseBlock(player, world, hand, hit));
        if (result != InteractionResult.PASS) ci.setReturnValue(result);
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void gp3d$useItem(ServerPlayer player, Level world, ItemStack stack, InteractionHand hand,
                              CallbackInfoReturnable<InteractionResult> ci)
    {
        InteractionResult result = QuiltPlatform.current().useItem.interact(listener ->
                listener.onUseItem(player, world, hand));
        if (result != InteractionResult.PASS) ci.setReturnValue(result);
    }
}

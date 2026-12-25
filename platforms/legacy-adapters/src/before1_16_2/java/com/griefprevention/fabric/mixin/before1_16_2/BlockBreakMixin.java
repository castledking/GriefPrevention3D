package com.griefprevention.fabric.mixin.before1_16_2;

import com.griefprevention.fabric.ModPlatform;
import com.griefprevention.fabric.legacy.before1_16_2.ServerHook;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Asks once vanilla has decided that the player can break the block, just before it does. */
@Mixin(ServerPlayerGameMode.class)
abstract class BlockBreakMixin
{
    @Shadow
    public ServerLevel level;
    @Shadow
    public ServerPlayer player;
    @Unique
    private BlockState griefPrevention$state;
    @Unique
    private BlockEntity griefPrevention$blockEntity;

    @Inject(method = "destroyBlock", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;playerWillDestroy(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)V"))
    private void griefPrevention$breaking(BlockPos pos, CallbackInfoReturnable<Boolean> callback)
    {
        BlockState state = this.level.getBlockState(pos);
        BlockEntity blockEntity = this.level.getBlockEntity(pos);
        for (ModPlatform.BlockBreakBeforeListener listener : ServerHook.BREAKING)
        {
            if (!listener.allowBlockBreak(this.level, this.player, pos, state, blockEntity))
            {
                for (ModPlatform.BlockBreakListener canceled : ServerHook.NOT_BROKEN)
                {
                    canceled.onBlockBreak(this.level, this.player, pos, state, blockEntity);
                }
                callback.setReturnValue(false);
                return;
            }
        }
        this.griefPrevention$state = state;
        this.griefPrevention$blockEntity = blockEntity;
    }

    @Inject(method = "destroyBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;destroy(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"))
    private void griefPrevention$broken(BlockPos pos, CallbackInfoReturnable<Boolean> callback)
    {
        BlockState state = this.griefPrevention$state;
        BlockEntity blockEntity = this.griefPrevention$blockEntity;
        this.griefPrevention$state = null;
        this.griefPrevention$blockEntity = null;
        for (ModPlatform.BlockBreakListener listener : ServerHook.BROKEN)
        {
            listener.onBlockBreak(this.level, this.player, pos, state, blockEntity);
        }
    }
}

package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldChunk.class)
abstract class ChunkMachineMixin
{
    @Inject(method = "getBlockEntityAt(III)Lnet/minecraft/block/entity/BlockEntity;", at = @At("HEAD"), cancellable = true)
    private void gp3d$lookup(int x, int y, int z, CallbackInfoReturnable<BlockEntity> ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.setReturnValue(null);
    }

    @Inject(method = "setBlockEntityAt(IIILnet/minecraft/block/entity/BlockEntity;)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$set(int x, int y, int z, BlockEntity tile, CallbackInfo ci)
    {
        if (!MachineAccess.setTile((WorldChunk) (Object) this, x, y, z, tile)) ci.cancel();
    }

    @Inject(method = "removeBlockEntityAt(III)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$remove(int x, int y, int z, CallbackInfo ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.cancel();
    }
}

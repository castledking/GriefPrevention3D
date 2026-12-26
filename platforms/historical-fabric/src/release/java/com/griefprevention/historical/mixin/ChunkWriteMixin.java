package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.Block;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldChunk.class)
abstract class ChunkWriteMixin
{
    @Inject(method = "setBlockWithMetadataAt(IIILnet/minecraft/block/Block;I)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$block(int x, int y, int z, Block block, int data, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.setReturnValue(false);
    }

    @Inject(method = "setBlockMetadataAt(IIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$metadata(int x, int y, int z, int data, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.setReturnValue(false);
    }
}

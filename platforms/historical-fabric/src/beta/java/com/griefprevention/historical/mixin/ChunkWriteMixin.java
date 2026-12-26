package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldChunk.class)
abstract class ChunkWriteMixin
{
    @Inject(method = "setBlockWithMetadataAt(IIIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$block(int x, int y, int z, int id, int data, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.setReturnValue(false);
    }

    @Inject(method = "setBlockAt(IIII)Z", at = @At("HEAD"), cancellable = true)
    private void gp3d$id(int x, int y, int z, int id, CallbackInfoReturnable<Boolean> ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.setReturnValue(false);
    }

    @Inject(method = "setBlockMetadataAt(IIII)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$metadata(int x, int y, int z, int data, CallbackInfo ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.cancel();
    }
}

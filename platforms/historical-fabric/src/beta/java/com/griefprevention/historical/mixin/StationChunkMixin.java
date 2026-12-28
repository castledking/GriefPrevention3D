package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** StationAPI replaces vanilla chunk writes. Only Babric uses these intermediary names. */
@Pseudo
@Mixin(targets = "net.modificationstation.stationapi.impl.world.chunk.FlattenedChunk", remap = false)
abstract class StationChunkMixin
{
    private static final String STATE = "Lnet/modificationstation/stationapi/api/block/BlockState;";

    // setBlockMetadataAt
    @Inject(method = "method_876(IIII)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$metadata(int x, int y, int z, int data, CallbackInfo ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.cancel();
    }

    // setBlockEntityAt
    @Inject(method = "method_862(IIILnet/minecraft/class_55;)V", at = @At("HEAD"), cancellable = true)
    private void gp3d$tile(int x, int y, int z, BlockEntity tile, CallbackInfo ci)
    {
        if (!MachineAccess.setTile((WorldChunk) (Object) this, x, y, z, tile)) ci.cancel();
    }

    @Inject(method = "setBlock(III" + STATE + "IZ)" + STATE, at = @At("HEAD"), cancellable = true)
    private void gp3d$block(int x, int y, int z, @Coerce Object state, int data, boolean notify,
                            CallbackInfoReturnable<Object> ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.setReturnValue(null);
    }

    @Inject(method = "setBlockState(III" + STATE + "Z)" + STATE, at = @At("HEAD"), cancellable = true)
    private void gp3d$state(int x, int y, int z, @Coerce Object state, boolean notify, CallbackInfoReturnable<Object> ci)
    {
        if (!MachineAccess.allowed((WorldChunk) (Object) this, x, y, z)) ci.setReturnValue(null);
    }
}

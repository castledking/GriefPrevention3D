package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.storage.AlphaChunkStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(AlphaChunkStorage.class)
abstract class ChunkStorageMixin
{
    @Redirect(method = "loadChunkFromNbt(Lnet/minecraft/world/World;Lnet/minecraft/nbt/NbtCompound;)Lnet/minecraft/world/chunk/WorldChunk;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/chunk/WorldChunk;addBlockEntity(Lnet/minecraft/block/entity/BlockEntity;)V"))
    private static void gp3d$restore(WorldChunk chunk, BlockEntity tile)
    {
        MachineAccess.restoreTile(chunk, tile);
    }
}

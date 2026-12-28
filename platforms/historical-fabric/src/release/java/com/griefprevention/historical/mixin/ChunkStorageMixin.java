package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import com.griefprevention.historical.SavedTick;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.storage.AnvilChunkStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(AnvilChunkStorage.class)
abstract class ChunkStorageMixin
{
    @Redirect(method = "createChunkFromNbt(Lnet/minecraft/world/World;Lnet/minecraft/nbt/NbtCompound;)Lnet/minecraft/world/chunk/WorldChunk;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/chunk/WorldChunk;addBlockEntity(Lnet/minecraft/block/entity/BlockEntity;)V"))
    private void gp3d$restore(WorldChunk chunk, BlockEntity tile)
    {
        MachineAccess.restoreTile(chunk, tile);
    }

    @Redirect(method = "createChunkFromNbt(Lnet/minecraft/world/World;Lnet/minecraft/nbt/NbtCompound;)Lnet/minecraft/world/chunk/WorldChunk;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;loadScheduledTick(IIILnet/minecraft/block/Block;II)V"))
    private void gp3d$restoreTick(World world, int x, int y, int z, Block block, int delay, int priority)
    {
        SavedTick.restore(world, x, y, z, block, delay, priority);
    }
}

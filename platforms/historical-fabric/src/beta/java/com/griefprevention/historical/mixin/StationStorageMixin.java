package com.griefprevention.historical.mixin;

import com.griefprevention.historical.MachineAccess;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

/** StationAPI loads flattened chunks without calling AlphaChunkStorage. */
@Pseudo
@Mixin(targets = "net.modificationstation.stationapi.impl.world.FlattenedWorldManager", remap = false)
abstract class StationStorageMixin
{
    @Redirect(method = "loadChunk(Lnet/minecraft/class_18;Lnet/minecraft/class_8;)Lnet/minecraft/class_43;",
            at = @At(value = "INVOKE", target = "Lnet/modificationstation/stationapi/impl/world/chunk/FlattenedChunk;method_867(Lnet/minecraft/class_55;)V"))
    private static void gp3d$restore(@Coerce Object chunk, BlockEntity tile)
    {
        MachineAccess.restoreTile((WorldChunk) chunk, tile);
    }
}

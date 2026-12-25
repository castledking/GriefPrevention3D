package com.griefprevention.fabric.mixin.before1_17;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.item.FallingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Only clients could ask where a block fell from. */
@Mixin(FallingBlockEntity.class)
public interface FallingBlockEntityAccessor
{
    @Accessor("DATA_START_POS")
    static EntityDataAccessor<BlockPos> griefPrevention$startPos()
    {
        throw new AssertionError();
    }
}

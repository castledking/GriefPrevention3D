package com.griefprevention.historical.mixin;

import com.griefprevention.historical.ChestReferences;
import net.minecraft.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockEntity.class)
abstract class MachineReferencesMixin implements ChestReferences.Holder
{
    // Keep the table on the actual tile. Modded tiles can override equals or
    // change their hash code on movement. Only a live chest access allocates it.
    @Unique private ChestReferences gp3d$exposed;

    @Override
    public ChestReferences gp3d$references(boolean create)
    {
        if (create && gp3d$exposed == null) gp3d$exposed = new ChestReferences();
        return gp3d$exposed;
    }
}

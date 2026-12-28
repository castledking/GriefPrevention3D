package com.griefprevention.historical.mixin;

import com.griefprevention.historical.InventoryReferences;
import net.minecraft.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockEntity.class)
abstract class MachineReferencesMixin implements InventoryReferences.Holder
{
    // Keep the table on the actual tile. Modded tiles can override equals or
    // change their hash code on movement. Only a live stack access allocates it.
    @Unique private InventoryReferences gp3d$exposed;

    @Override
    public InventoryReferences gp3d$references(boolean create)
    {
        if (create && gp3d$exposed == null) gp3d$exposed = new InventoryReferences();
        return gp3d$exposed;
    }
}

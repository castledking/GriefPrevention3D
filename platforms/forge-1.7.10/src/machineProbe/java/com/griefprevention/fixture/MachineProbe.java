package com.griefprevention.fixture;

import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

/** Acquired outside the tile tick. Both native Forge and hybrid probes exercise the same paths. */
final class MachineProbe
{
    private final int x, y, z;
    private final IInventory cached;
    private final Chunk chunk;

    MachineProbe(World level, int x, int y, int z)
    {
        this.x = x & 15;
        this.y = y;
        this.z = z & 15;
        chunk = level.func_72938_d(x, z);
        cached = (IInventory) level.func_147438_o(x, y, z);
        if (cached.func_70301_a(0) == null || cached.func_70301_a(1) != null)
            throw new AssertionError("Missing inventory control at " + x + "," + z);
        level.func_147465_d(x, y + 2, z, Blocks.field_150348_b, 0, 2);
    }

    /** Query the real block, metadata and slots, including a mutation through a pre-existing handle. */
    void tick(boolean allowed)
    {
        boolean write = chunk.func_150807_a(x, y + 2, z, Blocks.field_150340_R, 0);
        boolean meta = chunk.func_76589_b(x, y + 2, z, 1);
        boolean lookup = chunk.func_150806_e(x, y, z) != null;
        boolean read = cached.func_70301_a(0) != null;
        boolean extract = cached.func_70298_a(0, 1) != null;
        cached.func_70299_a(1, new ItemStack(Blocks.field_150340_R));
        boolean insert = cached.func_70304_b(1) != null;
        if (write != allowed || meta != allowed || lookup != allowed || read != allowed
                || extract != allowed || insert != allowed
                || chunk.func_150810_a(x, y + 2, z) != (allowed ? Blocks.field_150340_R : Blocks.field_150348_b)
                || chunk.func_76628_c(x, y + 2, z) != (allowed ? 1 : 0))
            throw new AssertionError("Machine expected " + allowed + ", chunk write/metadata/lookup "
                    + write + "/" + meta + "/" + lookup + ", cached read/extract/insert "
                    + read + "/" + extract + "/" + insert);
    }
}

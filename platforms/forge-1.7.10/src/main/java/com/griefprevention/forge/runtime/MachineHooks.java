package com.griefprevention.forge.runtime;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

/** Track the actual tile for one server tick. The installed platform supplies the claim lookup. */
public final class MachineHooks
{
    @FunctionalInterface
    public interface Policy
    {
        boolean allows(TileEntity tile, World world, int x, int y, int z);
    }

    private static final ThreadLocal<TileEntity> MACHINE = new ThreadLocal<>();
    static volatile Policy policy;

    private MachineHooks() {}

    public static void tick(TileEntity tile)
    {
        TileEntity previous = MACHINE.get();
        MACHINE.set(tile);
        try
        {
            tile.func_145845_h();
        }
        finally
        {
            if (previous == null) MACHINE.remove();
            else MACHINE.set(previous);
        }
    }

    public static boolean chunk(Chunk target, int x, int y, int z)
    {
        // Chunk APIs take local X/Z and absolute Y, including in negative chunks.
        return machine(target.field_76637_e, (target.field_76635_g << 4) + x, y, (target.field_76647_h << 4) + z);
    }

    public static boolean inventory(TileEntity target)
    {
        // A cached chest reference may predate the claim. Recheck at access, even on extraction.
        if (MACHINE.get() == null) return true;
        World world = target.func_145831_w();
        return world != null && machine(world, target.field_145851_c, target.field_145848_d, target.field_145849_e);
    }

    public static boolean machine(World world, int x, int y, int z)
    {
        TileEntity tile = MACHINE.get();
        if (tile == null || world.field_72995_K) return true;
        Policy active = policy;
        return active != null && active.allows(tile, world, x, y, z);
    }
}

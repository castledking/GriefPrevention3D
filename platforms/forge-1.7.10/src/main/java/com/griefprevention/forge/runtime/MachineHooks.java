package com.griefprevention.forge.runtime;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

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

    public static boolean machine(World world, int x, int y, int z)
    {
        TileEntity tile = MACHINE.get();
        if (tile == null || world.field_72995_K) return true;
        Policy active = policy;
        return active != null && active.allows(tile, world, x, y, z);
    }
}

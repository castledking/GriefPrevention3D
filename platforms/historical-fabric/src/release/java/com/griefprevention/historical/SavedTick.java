package com.griefprevention.historical;

import net.minecraft.block.Block;
import net.minecraft.world.World;

/** A saved custom block tick belongs to its own chunk, even during a machine-triggered load. */
public final class SavedTick
{
    private static final ThreadLocal<SavedTick> RESTORING = new ThreadLocal<>();
    private final World world;
    private final int x, y, z;
    private final Block block;

    private SavedTick(World world, int x, int y, int z, Block block)
    {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.block = block;
    }

    public static void restore(World world, int x, int y, int z, Block block, int delay, int priority)
    {
        if (MachineAccess.canSchedule(world, x, y, z, block))
        {
            world.loadScheduledTick(x, y, z, block, delay, priority);
            return;
        }
        RESTORING.set(new SavedTick(world, x, y, z, block));
        try
        {
            world.loadScheduledTick(x, y, z, block, delay, priority);
        }
        finally
        {
            RESTORING.remove();
        }
    }

    public static boolean consume(World world, int x, int y, int z, Block block)
    {
        SavedTick tick = RESTORING.get();
        if (tick == null || tick.world != world || tick.x != x || tick.y != y || tick.z != z || tick.block != block)
            return false;
        RESTORING.remove();
        return true;
    }
}

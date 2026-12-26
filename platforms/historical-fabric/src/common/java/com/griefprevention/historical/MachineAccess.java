package com.griefprevention.historical;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

/** Origin of a synchronous block-entity tick. World and inventory hooks share this scope. */
public final class MachineAccess
{
    private static final ThreadLocal<MachineAccess> CURRENT = ThreadLocal.withInitial(MachineAccess::new);
    private World origin;
    private int x, y, z;

    private MachineAccess() {}

    public static void tick(World world, BlockEntity tile)
    {
        MachineAccess scope = CURRENT.get();
        // Snapshot before calling mod code. A nested tick retains the initiating machine.
        if (scope.origin != null)
        {
            tile.tick();
            return;
        }
        scope.origin = world;
        scope.x = tile.x;
        scope.y = tile.y;
        scope.z = tile.z;
        try
        {
            tile.tick();
        }
        finally
        {
            scope.origin = null;
        }
    }

    public static boolean allowed(World world, int x, int y, int z)
    {
        MachineAccess scope = CURRENT.get();
        if (scope.origin == null) return true;
        if (scope.origin != world) return false;
        if (scope.x == x && scope.y == y && scope.z == z) return true;
        return HistoricalServer.sameClaim(world, scope.x, scope.y, scope.z, x, y, z);
    }

    public static boolean allowed(WorldChunk chunk, int x, int y, int z)
    {
        return allowed(chunk.world, (chunk.chunkX << 4) + x, y, (chunk.chunkZ << 4) + z);
    }

    public static boolean inventory(BlockEntity tile)
    {
        MachineAccess scope = CURRENT.get();
        if (scope.origin == null) return true;
        World world = Game.world(tile);
        if (!allowed(world, tile.x, tile.y, tile.z)) return false;
        if (scope.x == tile.x && scope.y == tile.y && scope.z == tile.z) return true;
        return !(tile instanceof ChestBlockEntity) || HistoricalServer.safeChest(world, tile.x, tile.y, tile.z);
    }
}

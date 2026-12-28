package com.griefprevention.historical;

import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Random;

/** Origin shared by the world and inventory hooks during tile, scheduled and random block ticks. */
public final class MachineAccess
{
    private static final ThreadLocal<MachineAccess> CURRENT = ThreadLocal.withInitial(MachineAccess::new);
    private World origin;
    private InventoryReferences.Holder machine;
    private int x, y, z;
    private WorldChunk restoringChunk;
    private BlockEntity restoringTile;

    private MachineAccess() {}

    private boolean enter(World world, int x, int y, int z)
    {
        // Snapshot before calling mod code. A nested tick retains the initiating machine.
        if (origin != null) return false;
        origin = world;
        this.x = x;
        this.y = y;
        this.z = z;
        return true;
    }

    public static void tick(World world, BlockEntity tile)
    {
        MachineAccess scope = CURRENT.get();
        boolean entered = scope.enter(world, tile.x, tile.y, tile.z);
        try
        {
            if (entered && !vanilla(tile))
            {
                scope.machine = (InventoryReferences.Holder) tile;
                InventoryReferences references = scope.machine.gp3d$references(false);
                if (references != null) references.revalidate();
            }
            tile.tick();
        }
        finally
        {
            if (entered)
            {
                scope.machine = null;
                scope.origin = null;
            }
        }
    }

    public static void shared(Object target, ItemStack stack)
    {
        if (stack == null) return;
        InventoryReferences.Holder machine = CURRENT.get().machine;
        if (machine != null && target instanceof BlockEntity && target instanceof InventoryReferences.Storage && vanilla(target))
            machine.gp3d$references(true).remember((BlockEntity) target, stack);
    }

    private static boolean vanilla(Object block)
    {
        // All supported intermediary mappings keep vanilla blocks and tiles in net.minecraft.
        return block != null && block.getClass().getName().startsWith("net.minecraft.");
    }

    public static boolean canSchedule(World world, int x, int y, int z, Block block)
    {
        // A machine must not activate a remote custom block as a new local actor.
        return CURRENT.get().origin == null || vanilla(block) || allowed(world, x, y, z);
    }

    public static void blockTick(Block block, World world, int x, int y, int z, Random random)
    {
        // Vanilla physics has its own policies. Both random and scheduled custom block
        // callbacks need a fresh origin unless a synchronous machine tick already owns it.
        if (vanilla(block))
        {
            block.tick(world, x, y, z, random);
            return;
        }
        MachineAccess scope = CURRENT.get();
        boolean entered = scope.enter(world, x, y, z);
        try
        {
            block.tick(world, x, y, z, random);
        }
        finally
        {
            if (entered) scope.origin = null;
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

    // A tick can request a chunk that was saved under a different claim. Restore its
    // tiles as world data while retaining the machine's permissions for every callback.
    public static void restoreTile(WorldChunk chunk, BlockEntity tile)
    {
        MachineAccess scope = CURRENT.get();
        if (scope.origin == null)
        {
            chunk.addBlockEntity(tile);
            return;
        }
        scope.restoringChunk = chunk;
        scope.restoringTile = tile;
        try
        {
            chunk.addBlockEntity(tile);
        }
        finally
        {
            scope.restoringChunk = null;
            scope.restoringTile = null;
        }
    }

    public static boolean setTile(WorldChunk chunk, int x, int y, int z, BlockEntity tile)
    {
        MachineAccess scope = CURRENT.get();
        if (scope.restoringChunk == chunk && scope.restoringTile == tile)
        {
            // Only the matching registration is exempt. Consume it before validation.
            scope.restoringChunk = null;
            scope.restoringTile = null;
            return true;
        }
        return allowed(chunk, x, y, z);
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

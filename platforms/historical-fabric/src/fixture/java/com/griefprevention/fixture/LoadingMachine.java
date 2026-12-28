package com.griefprevention.fixture;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.put;

/** Load a saved wilderness chest from a machine inside the transferred claim after restart. */
final class LoadingMachine extends BlockEntity
{
    private static final int X = 4104, Y = 111, Z = 8;
    private final ServerPlayerEntity player;

    static void seed(World world)
    {
        world.getChunkSource().loadChunk(X >> 4, Z >> 4);
        put(world, X, Y, Z, 54, 0);
        ((Inventory) world.getBlockEntity(X, Y, Z)).setItem(0, new ItemStack(byId(57), 13));
        if (ScheduledMachine.SAVES_TICKS)
        {
            put(world, X, Y + 3, Z, ScheduledMachine.ID, 0);
            ScheduledMachine.BLOCK.schedule(world, X, Y + 3, Z, 10000);
            if (!ScheduledMachine.BLOCK.pending(world, X, Y + 3, Z))
                throw new AssertionError("Failed to seed distant scheduled tick");
        }
    }

    @SuppressWarnings("unchecked")
    static void install(ServerPlayerEntity player)
    {
        player.world.blockEntities.add(new LoadingMachine(player));
    }

    private LoadingMachine(ServerPlayerEntity player)
    {
        this.player = player;
        world = player.world;
        x = 40;
        y = 104;
        z = 108;
    }

    @Override public void tick()
    {
        if (world.isChunkLoaded(X, Y, Z)) throw new AssertionError("Distant chest already loaded");
        WorldChunk chunk = world.getChunkSource().loadChunk(X >> 4, Z >> 4);
        if (chunk.getBlockEntityAt(X & 15, Y, Z & 15) != null || world.getBlockEntity(X, Y, Z) != null)
            throw new AssertionError("Machine read across claim after chunk load");
        chunk.setBlockEntityAt(X & 15, Y, Z & 15, new ChestBlockEntity());
        markRemoved();
        Blocks.reply(player, "verified loadDistant");
    }

    static void verify(World world)
    {
        Inventory chest = (Inventory) world.getBlockEntity(X, Y, Z);
        if (chest == null || chest.getItem(0) == null || chest.getItem(0).size != 13)
            throw new AssertionError("Machine-triggered chunk load lost saved chest contents");
        if (ScheduledMachine.SAVES_TICKS && !ScheduledMachine.BLOCK.pending(world, X, Y + 3, Z))
            throw new AssertionError("Machine-triggered chunk load lost a saved scheduled tick");
    }
}

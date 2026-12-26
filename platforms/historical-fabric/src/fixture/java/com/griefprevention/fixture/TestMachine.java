package com.griefprevention.fixture;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** An independent machine with no GP3D calls. Run through the world's real tile tick loop. */
final class TestMachine extends BlockEntity
{
    private final ServerPlayerEntity observer;
    private final int inside;
    private final int outside;
    private final ChestBlockEntity first;
    private final ChestBlockEntity second;

    @SuppressWarnings("unchecked")
    static void install(ServerPlayerEntity player)
    {
        // Register one-shot ticks only. No unregistered tile is serialized to the chunk.
        player.world.blockEntities.add(new TestMachine(player.world, 12, 105, 11, 13, null));
        player.world.blockEntities.add(new TestMachine(player.world, 10, 111, 9, 12, player));
    }

    private TestMachine(World world, int x, int z, int inside, int outside, ServerPlayerEntity observer)
    {
        this.world = world;
        this.x = x;
        this.y = 114;
        this.z = z;
        this.inside = inside;
        this.outside = outside;
        this.observer = observer;
        first = prepare(inside);
        second = prepare(outside);
    }

    private ChestBlockEntity prepare(int tx)
    {
        put(world, tx, y, z, 1, 0);
        put(world, tx, y + 1, z, 35, 0);
        put(world, tx, y + 2, z, 35, 0);
        put(world, tx, y + 3, z, 54, 0);
        ChestBlockEntity chest = (ChestBlockEntity) world.getBlockEntity(tx, y + 3, z);
        chest.setItem(0, new ItemStack(byId(1)));
        return chest;
    }

    @Override
    public void tick()
    {
        attempt(inside, first, x == 10);
        attempt(outside, second, x == 12);
        markRemoved();
        if (observer != null) Blocks.reply(observer, "verified environment");
    }

    private void attempt(int tx, ChestBlockEntity cached, boolean allowed)
    {
        put(world, tx, y, z, 3, 0);
        Blocks.faceWest(world, tx, y + 1, z);
        world.getChunk(tx, z).setBlockMetadataAt(tx & 15, y + 2, z & 15, 4);
        boolean visible = world.getBlockEntity(tx, y + 3, z) != null;
        if ((world.getChunk(tx, z).getBlockEntityAt(tx & 15, y + 3, z & 15) != null) != allowed)
            throw new AssertionError("Chunk lookup at " + tx);
        boolean readable = cached.getItem(0) != null;
        boolean removed = cached.removeItem(0, 1) != null;
        cached.setItem(1, new ItemStack(byId(3)));
        Blocks.insert(cached, allowed);
        if ((get(world, tx, y, z) == 3) != allowed || visible != allowed || readable != allowed || removed != allowed)
            throw new AssertionError("Tile tick from " + x + " to " + tx + ", wrote=" + (get(world, tx, y, z) == 3)
                    + ", lookup=" + visible + ", read=" + readable + ", extracted=" + removed);
    }

    static void verify(World world)
    {
        // Observe from the next player command, after both tick contexts have exited.
        verify(world, 11, 105, false);
        verify(world, 13, 105, true);
        verify(world, 9, 111, true);
        verify(world, 12, 111, false);
    }

    private static void verify(World world, int x, int z, boolean allowed)
    {
        ChestBlockEntity chest = (ChestBlockEntity) world.getBlockEntity(x, 117, z);
        if (get(world, x, 114, z) != (allowed ? 3 : 1)
                || world.getBlockMetadata(x, 115, z) != (allowed ? 4 : 0)
                || world.getBlockMetadata(x, 116, z) != (allowed ? 4 : 0)
                || (chest.getItem(0) == null) != allowed || (chest.getItem(1) != null) != allowed)
            throw new AssertionError("Tile side effects at " + x + ", " + z + ", expected allowed=" + allowed);
    }
}

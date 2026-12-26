package com.griefprevention.fixture;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.DoubleInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** An independent machine with no GP3D calls. Run through the world's real tile tick loop. */
final class TestMachine extends BlockEntity
{
    private static final int BASE_Y = 114;
    private final ServerPlayerEntity observer;
    private final Target inside;
    private final Target outside;
    private final DoubleInventory mixed;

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
        this.observer = observer;
        this.x = x;
        this.y = BASE_Y;
        this.z = z;
        this.inside = new Target(world, inside, z);
        this.outside = new Target(world, outside, z);
        // Mods can combine non-adjacent inventories. Each machine can access only
        // one half, first for the machine inside the claim and second for the other.
        mixed = new DoubleInventory("mixed", this.inside.cached[0], this.outside.cached[0]);
    }

    private static int adjacentZ(int z) { return z == 105 ? z + 1 : z - 1; }

    // Leave air gaps so a hopper cannot independently change another inventory.
    private static int inventoryY(int index) { return BASE_Y + 3 + 2 * index; }

    private static final class Target
    {
        final int x;
        final Inventory[] cached = new Inventory[Blocks.INVENTORIES.length];
        final DoubleInventory pair;

        Target(World world, int x, int z)
        {
            this.x = x;
            put(world, x, BASE_Y, z, 1, 0);
            put(world, x, BASE_Y + 1, z, 35, 0);
            put(world, x, BASE_Y + 2, z, 35, 0);
            for (int i = 0; i < cached.length; ++i)
            {
                int y = inventoryY(i);
                put(world, x, y, z, Blocks.INVENTORIES[i], 0);
                cached[i] = (Inventory) world.getBlockEntity(x, y, z);
                cached[i].setItem(0, new ItemStack(byId(1)));
            }
            put(world, x, inventoryY(0), adjacentZ(z), 54, 0);
            Inventory adjacent = (Inventory) world.getBlockEntity(x, inventoryY(0), adjacentZ(z));
            pair = new DoubleInventory("pair", adjacent, cached[0]);
        }
    }

    @Override
    public void tick()
    {
        attempt(inside, x == 10);
        attempt(outside, x == 12);
        Blocks.insert(this, mixed, false);
        markRemoved();
        if (observer != null) Blocks.reply(observer, "verified environment");
    }

    private void attempt(Target target, boolean allowed)
    {
        int tx = target.x;
        put(world, tx, y, z, 3, 0);
        Blocks.faceWest(world, tx, y + 1, z);
        world.getChunk(tx, z).setBlockMetadataAt(tx & 15, y + 2, z & 15, 4);
        if ((get(world, tx, y, z) == 3) != allowed)
            throw new AssertionError("Tile write from " + x + " to " + tx);
        for (int i = 0; i < target.cached.length; ++i)
        {
            Inventory cached = target.cached[i];
            int ty = inventoryY(i);
            boolean visible = world.getBlockEntity(tx, ty, z) != null;
            boolean inChunk = world.getChunk(tx, z).getBlockEntityAt(tx & 15, ty, z & 15) != null;
            boolean readable = cached.getItem(0) != null;
            boolean removed = cached.removeItem(0, 1) != null;
            cached.setItem(1, new ItemStack(byId(3)));
            if (visible != allowed || inChunk != allowed || readable != allowed || removed != allowed)
                throw new AssertionError("Tile tick from " + x + " to " + tx + ", block=" + Blocks.INVENTORIES[i]
                        + ", lookup=" + visible + ", chunk=" + inChunk + ", read=" + readable + ", extracted=" + removed);
        }
        target.pair.setItem(2, new ItemStack(byId(1)));
        Blocks.insert(this, target.cached[0], allowed);
        Blocks.insert(this, target.pair, allowed);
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
        for (int i = 0; i < Blocks.INVENTORIES.length; ++i)
        {
            Inventory inventory = (Inventory) world.getBlockEntity(x, inventoryY(i), z);
            if ((inventory.getItem(0) == null) != allowed || (inventory.getItem(1) != null) != allowed)
                throw new AssertionError("Inventory side effects at " + x + ", " + z + ", block=" + Blocks.INVENTORIES[i]);
        }
        Inventory adjacent = (Inventory) world.getBlockEntity(x, inventoryY(0), adjacentZ(z));
        if (get(world, x, BASE_Y, z) != (allowed ? 3 : 1)
                || adjacent.getItem(0) != null || (adjacent.getItem(2) != null) != allowed
                || world.getBlockMetadata(x, BASE_Y + 1, z) != (allowed ? 4 : 0)
                || world.getBlockMetadata(x, BASE_Y + 2, z) != (allowed ? 4 : 0))
            throw new AssertionError("Tile side effects at " + x + ", " + z + ", expected allowed=" + allowed);
    }
}

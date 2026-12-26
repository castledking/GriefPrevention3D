package com.griefprevention.fixture;

import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import java.util.Random;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** A registered test block without a block entity. The world invokes its callback after the machine tick. */
public final class ScheduledMachine extends Blocks.TickBlock
{
    private static final int Y = 93;
    public static final ScheduledMachine BLOCK = new ScheduledMachine();

    private ScheduledMachine() {}

    void randomTicks(boolean enabled)
    {
        setTicksRandomly(enabled);
    }

    void install(World world)
    {
        // Beta drops a scheduled tick if any chunk within eight blocks is still unloaded.
        for (int x : new int[]{0, 20})
            for (int z : new int[]{97, 119}) world.getChunk(x, z);
        for (int z : new int[]{105, 111})
        {
            for (int x : new int[]{10, 12})
            {
                put(world, x, Y, z, ID, 0);
                put(world, x, Y + 1, z, 1, 0);
                put(world, x, Y + 2, z, 54, 0);
                chest(world, x, z).setItem(0, new ItemStack(byId(1)));
                put(world, x, Y + 3, z, 0, 0);
            }
        }
        // Unscoped control inside the claim. Wait for a real scheduled tick before verifying either row.
        put(world, 8, Y, 105, ID, 0);
        schedule(world, 8, Y, 105, 5);
    }

    void enqueue(World world, int z)
    {
        schedule(world, 10, Y, z, 1);
        schedule(world, 12, Y, z, 1);
    }

    private static Inventory chest(World world, int x, int z)
    {
        return (Inventory) world.getBlockEntity(x, Y + 2, z);
    }

    @Override
    public void tick(World world, int x, int y, int z, Random random)
    {
        if (RandomMachine.dispatch(world, x, y, z)) return;
        if (z == 108)
        {
            QueuedMachine.dispatch(world, x, y, z);
            return;
        }
        if (x == 8)
        {
            Blocks.reply((ServerPlayerEntity) world.getPlayer("GuestTester"), "verified environment");
            return;
        }
        put(world, x, Y + 3, z, 3, 0);
        if (x != (z == 105 ? 12 : 10)) return;
        for (int tx : new int[]{10, 12})
        {
            put(world, tx, Y + 1, z, 3, 0);
            Inventory inventory = chest(world, tx, z);
            if (inventory != null) inventory.removeItem(0, 1);
        }
    }

    static void verify(World world)
    {
        // Remove the custom block before shutdown. Only vanilla markers and contents persist.
        if (get(world, 8, Y, 105) == ID) put(world, 8, Y, 105, 0, 0);
        for (int z : new int[]{105, 111})
        {
            for (int x : new int[]{10, 12})
            {
                if (get(world, x, Y, z) == ID) put(world, x, Y, z, 0, 0);
                boolean local = x == (z == 105 ? 12 : 10);
                boolean ran = get(world, x, Y + 3, z) == 3;
                boolean wrote = get(world, x, Y + 1, z) == 3;
                boolean took = chest(world, x, z).getItem(0) == null;
                if (ran != local || wrote != local || took != local)
                    throw new AssertionError("Scheduled machine at " + x + "," + z
                            + ", ran=" + ran + ", wrote=" + wrote + ", took=" + took);
            }
        }
    }
}

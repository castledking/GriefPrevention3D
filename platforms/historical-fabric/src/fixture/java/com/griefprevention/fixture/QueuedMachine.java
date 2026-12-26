package com.griefprevention.fixture;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** Two real tile ticks schedule work on their own columns. X=44 changes sides before dispatch. */
final class QueuedMachine extends BlockEntity
{
    private static final int EDGE = 44, Z = 108;
    // 1.7.10 saves pending ticks in a two-block overlap with the next chunk.
    // At X=46, chunk 3 could replay a completed tick saved during the first test.
    private static final int[] SOURCES = {EDGE - 2, EDGE + 1};
    private static int queued, completed;
    private static ServerPlayerEntity waiting;
    private final boolean transfer;

    private static int level(int x, boolean transfer)
    {
        return (transfer ? 80 : 72) + x - EDGE;
    }

    private QueuedMachine(World world, int x, boolean transfer)
    {
        this.world = world;
        this.x = x;
        this.y = level(x, transfer) - 1;
        this.z = Z;
        this.transfer = transfer;
    }

    static void move(ServerPlayerEntity player)
    {
        put(player.world, 40, 103, Z, 1, 0);
        put(player.world, 40, 104, Z, 0, 0);
        put(player.world, 40, 105, Z, 0, 0);
        player.networkHandler.teleport(40.5, 104, Z + .5, 0, 0);
    }

    @SuppressWarnings("unchecked")
    static void install(ServerPlayerEntity player, boolean transfer)
    {
        World world = player.world;
        waiting = player;
        queued = 0;
        for (int x : SOURCES)
        {
            int y = level(x, transfer);
            put(world, x, y, Z, ScheduledMachine.ID, 0);
            put(world, x, y + 1, Z, 0, 0);
            put(world, x, y + 2, Z, 54, 0);
            put(world, EDGE, y, Z, 1, 0);
            put(world, EDGE, y + 1, Z, 54, 0);
            chest(world, EDGE, y + 1).setItem(0, new ItemStack(byId(57), 2));
            world.blockEntities.add(new QueuedMachine(world, x, transfer));
        }
    }

    @Override public void tick()
    {
        // At radius 4 the inner machine sees the chest. At radius 3 the outer machine sees it.
        boolean visible = chest(world, EDGE, y + 2) != null;
        check(visible == (transfer ? x > EDGE : x < EDGE), "initial access", x, y);
        ScheduledMachine.BLOCK.schedule(world, x, y + 1, Z, transfer ? 400 : 80);
        markRemoved();
        if (++queued == SOURCES.length)
        {
            Blocks.reply(waiting, transfer ? "verified queueTransfer" : "verified queueShrink");
            waiting = null;
        }
    }

    static void await(ServerPlayerEntity player, boolean transfer)
    {
        World world = player.world;
        if (transfer)
        {
            verify(world, false, true);
            if (!ScheduledMachine.SAVES_TICKS)
            {
                // Beta stores the custom blocks but has no TileTicks field. Resume only unfinished work.
                for (int x : SOURCES)
                {
                    int y = level(x, true);
                    check(!ScheduledMachine.BLOCK.pending(world, x, y, Z), "expected volatile Beta queue", x, y);
                    check(get(world, x, y, Z) == ScheduledMachine.ID && world.isAir(x, y + 1, Z),
                            "unfinished Beta machine", x, y);
                    ScheduledMachine.BLOCK.schedule(world, x, y, Z, 5);
                }
            }
        }
        verify(world, transfer, false);
        completed = 0;
        waiting = player;
    }

    static void dispatch(World world, int x, int y, int z)
    {
        boolean transfer = y == level(x, true);
        check(waiting != null && z == Z && y == level(x, transfer), "unexpected callback", x, y);
        // A local marker proves that the callback ran even if both remote operations were denied.
        put(world, x, y + 1, z, 3, 0);
        put(world, EDGE, y, z, 3, 0);
        Inventory remote = chest(world, EDGE, y + 1);
        if (remote != null) chest(world, x, y + 2).setItem(0, remote.removeItem(0, 1));
        System.out.println("[GP3D test] queued callback x=" + x + " y=" + y);
        if (++completed == SOURCES.length)
        {
            Blocks.reply(waiting, transfer ? "verified waitTransfer" : "verified waitShrink");
            waiting = null;
        }
    }

    // Run outside the machine scope. Neither a null lookup nor a callback's return value proves protection.
    static void verify(World world, boolean transfer, boolean done)
    {
        for (int x : SOURCES)
        {
            int y = level(x, transfer);
            check(ScheduledMachine.BLOCK.pending(world, x, y, Z) != done, "queue membership", x, y);
            int id = get(world, x, y, Z);
            check(id == ScheduledMachine.ID, "expected scheduled block, found " + id, x, y);
            check(get(world, x, y + 1, Z) == (done ? 3 : 0), "local marker", x, y);
            boolean allowed = done && (transfer ? x < EDGE : x > EDGE);
            check(get(world, EDGE, y, Z) == (allowed ? 3 : 1), "remote block", x, y);
            checkChest(world, x, y + 2, allowed ? 1 : 0);
            checkChest(world, EDGE, y + 1, allowed ? 1 : 2);
        }
    }

    private static Inventory chest(World world, int x, int y)
    {
        return (Inventory) world.getBlockEntity(x, y, Z);
    }

    private static void checkChest(World world, int x, int y, int count)
    {
        Inventory chest = chest(world, x, y);
        check(chest != null, "missing chest", x, y);
        ItemStack stack = chest.getItem(0);
        check(count == 0 ? stack == null : stack != null && stack.getItem() == new ItemStack(byId(57)).getItem()
                && stack.size == count && stack.getDamage() == 0, "expected " + count + " diamond blocks", x, y);
        for (int slot = 1; slot < chest.getSize(); slot++)
            check(chest.getItem(slot) == null, "extra items in slot " + slot, x, y);
    }

    private static void check(boolean passed, String what, int x, int y)
    {
        if (!passed) throw new AssertionError("Queued machine " + what + " at " + x + "," + y + "," + Z);
    }
}

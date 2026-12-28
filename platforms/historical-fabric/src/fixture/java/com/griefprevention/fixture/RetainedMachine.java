package com.griefprevention.fixture;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import static com.griefprevention.fixture.Blocks.RETAINED_BLOCKS;
import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.put;

/** Keep a live read and a live insertion across two ticks separated by a real claim edit. */
final class RetainedMachine extends BlockEntity
{
    private static final int Y = 88;
    private static RetainedMachine pending;

    private final ItemStack[] reads = new ItemStack[2 * RETAINED_BLOCKS.length];
    private final ItemStack[] writes = new ItemStack[2 * RETAINED_BLOCKS.length];
    private String action;

    @SuppressWarnings("unchecked")
    static void install(World world, boolean wilderness, String action)
    {
        if (pending != null) throw new AssertionError("Previous retention check still active");
        pending = new RetainedMachine(world, wilderness ? 13 : 11, wilderness ? 108 : 110);
        pending.action = action;
        world.blockEntities.add(pending);
    }

    private RetainedMachine(World world, int x, int z)
    {
        this.world = world;
        this.x = x;
        this.y = Y;
        this.z = z;
        // The target at X 12 crosses the boundary. Its counterpart stays local.
        for (int i = 0; i < reads.length; i++)
        {
            int tx = targetX(i), ty = targetY(i / 2);
            put(world, tx, ty, z, RETAINED_BLOCKS[i / 2], 0);
            inventory(world, tx, ty, z).setItem(0, new ItemStack(byId(1), 7));
        }
    }

    private int targetX(int index) { return index % 2 == 0 ? 12 : 2 * x - 12; }

    // Leave an air gap between inventories so no automatic transfers run.
    private static int targetY(int type) { return Y + 2 * type; }

    static void mutate(String action)
    {
        if (pending == null || pending.action != null) throw new AssertionError("Missing cached items");
        pending.action = action;
    }

    private static Inventory inventory(World world, int x, int y, int z)
    {
        return (Inventory) world.getBlockEntity(x, y, z);
    }

    @Override
    public void tick()
    {
        if (action == null) return;
        boolean caching = reads[0] == null;
        for (int i = 0; i < reads.length; i++)
        {
            if (caching)
            {
                Inventory inventory = inventory(world, targetX(i), targetY(i / 2), z);
                reads[i] = inventory.getItem(0);
                writes[i] = new ItemStack(byId(35), 5);
                inventory.setItem(1, writes[i]);
            }
            else
            {
                // No lookup, slot method or setter on this tick.
                reads[i].size -= 2;
                writes[i].setDamage(4);
            }
        }
        if (!caching)
        {
            markRemoved();
            pending = null;
        }
        Blocks.reply((ServerPlayerEntity) world.getPlayer("GuestTester"), "verified " + action);
        action = null;
    }

    static void verify(World world)
    {
        if (pending != null) throw new AssertionError("Machine has not run");
        ItemStack stone = new ItemStack(byId(1)), wool = new ItemStack(byId(35));
        StringBuilder failures = new StringBuilder();
        for (int z : new int[]{108, 110})
        {
            for (int i = 0; i < RETAINED_BLOCKS.length; i++)
            {
                int y = targetY(i);
                for (int x : new int[]{12, z == 108 ? 14 : 10})
                {
                    Inventory target = inventory(world, x, y, z);
                    ItemStack read = target.getItem(0), written = target.getItem(1);
                    if (read == null || read.getItem() != stone.getItem() || written == null || written.getItem() != wool.getItem())
                        throw new AssertionError("Missing retained stone/wool at " + x + "," + y + "," + z);
                    boolean local = x != 12;
                    if (read.size != (local ? 5 : 7) || written.size != 5 || written.getDamage() != (local ? 4 : 0))
                        failures.append(" block=").append(RETAINED_BLOCKS[i]).append(" x=").append(x)
                                .append(" z=").append(z).append(" count=").append(read.size)
                                .append(" inserted=").append(written.size).append(" damage=").append(written.getDamage());
                }
            }
        }
        if (failures.length() != 0) throw new AssertionError("Retained stacks:" + failures);
        System.out.println("[GP3D test] Retained reads and insertions verified after creation and shrink, types="
                + RETAINED_BLOCKS.length);
    }
}

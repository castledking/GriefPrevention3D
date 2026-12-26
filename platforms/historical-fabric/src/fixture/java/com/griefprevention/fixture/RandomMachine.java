package com.griefprevention.fixture;

import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;
import net.minecraft.world.World;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** Let the game pick real random ticks on both sides of the claim. No call to scheduleTick. */
final class RandomMachine
{
    private static final int INSIDE = 10, OUTSIDE = 13, Z = 108;
    private static final int[] TARGETS = {INSIDE, OUTSIDE};
    private static final Inventory[][] chests = new Inventory[2][2];
    private static ServerPlayerEntity waiting;
    private static int callbacks;

    private static void fill(World world, int id)
    {
        // Fill part of a single ticking section in the disposable test world. The claim
        // spans X=5..11 and Z=105..111, leaving four wilderness columns on its east side.
        for (int x = 5; x <= 15; x++)
            for (int z = 105; z <= 111; z++)
                for (int y = 64; y < 80; y++) put(world, x, y, z, id, 0);
    }

    static void install(ServerPlayerEntity player)
    {
        World world = player.world;
        waiting = player;
        callbacks = 0;
        for (int side = 0; side < 2; side++)
        {
            int y = 81 + side * 3;
            for (int target = 0; target < 2; target++)
            {
                int x = TARGETS[target];
                put(world, x, y, Z, 1, 0);
                put(world, x, y + 1, Z, 54, 0);
                Inventory chest = (Inventory) world.getBlockEntity(x, y + 1, Z);
                chest.setItem(0, new ItemStack(byId(57), 2));
                chests[side][target] = chest;
            }
        }
        ScheduledMachine.BLOCK.randomTicks(true);
        fill(world, ScheduledMachine.ID);
    }

    static boolean dispatch(World world, int x, int y, int z)
    {
        if (y < 64 || y >= 80 || x < 5 || x > 15 || z < 105 || z > 111) return false;
        int side = x <= 11 ? 0 : 1;
        if ((callbacks & (1 << side)) != 0) return true;
        callbacks |= 1 << side;
        for (int target = 0; target < 2; target++)
        {
            put(world, TARGETS[target], 81 + side * 3, Z, 3, 0);
            chests[side][target].removeItem(0, 1);
        }
        System.out.println("[GP3D test] random callback side=" + side + " at " + x + "," + y + "," + z);
        if (callbacks == 3)
        {
            Blocks.reply(waiting, "verified randomTicks");
            waiting = null;
        }
        return true;
    }

    static void verify(World world)
    {
        // Check the real contents outside the callback's machine scope.
        fill(world, 0);
        ScheduledMachine.BLOCK.randomTicks(false);
        if (callbacks != 3) throw new AssertionError("Missing random ticks");
        boolean passed = true;
        for (int side = 0; side < 2; side++)
        {
            int y = 81 + side * 3;
            for (int target = 0; target < 2; target++)
            {
                int x = TARGETS[target];
                boolean local = side == target;
                int block = get(world, x, y, Z);
                Inventory chest = (Inventory) world.getBlockEntity(x, y + 1, Z);
                int count = chest.getItem(0).size;
                System.out.println("[GP3D test] random machine side=" + side + " target=" + x
                        + " block=" + block + " diamonds=" + count);
                if (chest != chests[side][target] || block != (local ? 3 : 1) || count != (local ? 1 : 2))
                    passed = false;
                chests[side][target] = null;
            }
        }
        if (!passed) throw new AssertionError("Unexpected block or chest after random ticks");
    }
}

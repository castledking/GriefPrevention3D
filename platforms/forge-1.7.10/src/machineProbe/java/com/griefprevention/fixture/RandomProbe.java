package com.griefprevention.fixture;

import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import java.util.Random;

/** The live resize leaves X=35 inside and X=36 outside on Forge and both hybrid families. */
final class RandomProbe extends Block
{
    private static final RandomProbe BLOCK = new RandomProbe();
    private static final IInventory[][] chests = new IInventory[2][2];
    private static int callbacks;

    private RandomProbe()
    {
        super(Material.field_151576_e);
        func_149663_c("gp3d_random");
        func_149675_a(true);
    }

    static void register()
    {
        GameRegistry.registerBlock(BLOCK, "gp3d_random");
    }

    private static void fill(World world, Block block)
    {
        // Both halves of the patch are in one active chunk section. Let the game
        // select a random source on each side without scheduling any updates.
        for (int x = 32; x < 40; x++)
            for (int z = 32; z < 36; z++)
                for (int y = 80; y < 96; y++)
                    world.func_147465_d(x, y, z, block, 0, 2);
    }

    static void start(World world)
    {
        callbacks = 0;
        for (int side = 0; side < 2; side++)
        {
            int y = 96 + side * 3;
            for (int target = 0; target < 2; target++)
            {
                int x = 34 + 4 * target;
                world.func_147449_b(x, y, 34, Blocks.field_150348_b);
                world.func_147449_b(x, y + 1, 34, Blocks.field_150486_ae);
                IInventory chest = (IInventory) world.func_147438_o(x, y + 1, 34);
                chest.func_70299_a(0, new ItemStack(Items.field_151045_i, 2));
                chests[side][target] = chest;
            }
        }
        fill(world, BLOCK);
    }

    @Override public void func_149674_a(World world, int x, int y, int z, Random random)
    {
        int side = x <= 35 ? 0 : 1;
        if ((callbacks & (1 << side)) != 0) return;
        callbacks |= 1 << side;
        for (int target = 0; target < 2; target++)
        {
            world.func_147449_b(34 + 4 * target, 96 + 3 * side, 34, Blocks.field_150340_R);
            chests[side][target].func_70298_a(0, 1);
        }
        System.out.println("GP3D random source side=" + side + " at " + x + "," + y + "," + z);
        if (callbacks == 3) System.out.println("GP3D random callbacks complete");
    }

    static void verify(World world, boolean restart)
    {
        // Read from the world after both callbacks have returned. The machine
        // itself might see an empty slot because its access was denied.
        if (!restart) fill(world, Blocks.field_150350_a);
        boolean passed = callbacks == (restart ? 0 : 3);
        for (int side = 0; side < 2; side++)
        {
            int y = 96 + side * 3;
            for (int target = 0; target < 2; target++)
            {
                int x = 34 + 4 * target;
                boolean local = side == target;
                Block block = world.func_147439_a(x, y, 34);
                IInventory chest = (IInventory) world.func_147438_o(x, y + 1, 34);
                int count = chest.func_70301_a(0).field_77994_a;
                System.out.println("GP3D random restart=" + restart + " side=" + side + " target=" + x
                        + " wrote=" + (block == Blocks.field_150340_R) + " diamonds=" + count);
                if (block != (local ? Blocks.field_150340_R : Blocks.field_150348_b)
                        || (!restart && chest != chests[side][target]) || count != (local ? 1 : 2)) passed = false;
                chests[side][target] = null;
            }
        }
        if (!passed) throw new AssertionError("Unexpected block or inventory after random machine ticks");
    }
}

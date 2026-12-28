package com.griefprevention.fixture;

import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.NextTickListEntry;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.List;
import java.util.Random;

/** Two stationary machines target X=36 while the player moves the claim edge over that column. */
final class QueuedProbe
{
    private static final int Z = 34, EDGE = 36;
    private static final Block delayed = new Block(Material.field_151576_e)
    {
        @Override public void func_149674_a(World world, int x, int y, int z, Random random)
        {
            // A local marker proves even the denied callback ran. Inspect the actual remote
            // block and chest later from the console, outside the machine's tick scope.
            world.func_147449_b(x, y + 1, z, Blocks.field_150340_R);
            boolean wrote = world.func_147449_b(EDGE, y, z, Blocks.field_150340_R);
            IInventory chest = (IInventory) world.func_147438_o(EDGE, y + 1, z);
            boolean took = chest != null && chest.func_70298_a(0, 1) != null;
            System.out.println("GP3D queued callback ran x=" + x + " y=" + y + " write=" + wrote + " take=" + took);
        }
    }.func_149663_c("gp3d_queued");

    static void register()
    {
        GameRegistry.registerBlock(delayed, "gp3d_queued");
        RetainedInventories.register();
    }

    private static int level(int x, boolean restart)
    {
        return (restart ? 64 : 52) + (x - EDGE);
    }

    // X=34 and the edge start in one claim. After shrinking, X=38 and the
    // edge start in wilderness. A resize separates the two inventories each time.
    private static boolean initiallyTogether(int x, boolean restart)
    {
        return restart ? x > EDGE : x < EDGE;
    }

    static void start(World world, Block machine, boolean restart)
    {
        for (int x : new int[]{EDGE - 2, EDGE + 2})
        {
            int y = level(x, restart);
            if (!restart) world.func_147449_b(x, 4, Z, machine);
            world.func_147449_b(x, y, Z, delayed);
            world.func_147449_b(EDGE, y + 32, Z, delayed);
            world.func_147449_b(EDGE, y, Z, Blocks.field_150348_b);
            world.func_147449_b(EDGE, y + 1, Z, Blocks.field_150486_ae);
            IInventory chest = (IInventory) world.func_147438_o(EDGE, y + 1, Z);
            chest.func_70299_a(0, new ItemStack(Items.field_151045_i, 2));
            if (initiallyTogether(x, restart))
            {
                world.func_147449_b(x, y + 2, Z, Blocks.field_150486_ae);
                IInventory local = (IInventory) world.func_147438_o(x, y + 2, Z);
                local.func_70299_a(1, new ItemStack(Items.field_151045_i, 5));
                chest.func_70299_a(1, new ItemStack(Items.field_151045_i, 5));
                chest.func_70299_a(3, new ItemStack(Items.field_151045_i, 2));
                Source source = (Source) world.func_147438_o(x, 4, Z);
                source.localStock = new RetainedInventories(world, x, Z, restart);
                source.edgeStock = new RetainedInventories(world, EDGE, Z, restart);
            }
            ((Source) world.func_147438_o(x, 4, Z)).queueLevel = y;
        }
    }

    static class Source extends TileEntity
    {
        private int queueLevel;
        private int chestY;
        private ItemStack remote, local, inserted, extracted;
        private RetainedInventories localStock, edgeStock;

        @Override public void func_145845_h()
        {
            if (remote != null && func_145831_w().func_147438_o(EDGE, chestY, Z) == null)
            {
                // The resize now prevents finding the remote tile. Use only references
                // retained from the earlier tick, without calling any inventory methods.
                remote.field_77994_a--;
                local.field_77994_a--;
                extracted.field_77994_a--;
                inserted.field_77994_a--;
                inserted.func_151001_c("Changed");
                localStock.mutate();
                edgeStock.mutate();
                remote = local = extracted = inserted = null;
                System.out.println("GP3D retained references exercised x=" + field_145851_c);
            }
            if (queueLevel == 0) return;
            if (initiallyTogether(field_145851_c, queueLevel == level(field_145851_c, true)))
            {
                chestY = queueLevel + 1;
                IInventory chest = (IInventory) func_145831_w().func_147438_o(EDGE, chestY, Z);
                IInventory own = (IInventory) func_145831_w().func_147438_o(field_145851_c, queueLevel + 2, Z);
                local = own.func_70301_a(1);
                remote = chest.func_70301_a(1);
                inserted = new ItemStack(Items.field_151045_i, 7).func_151001_c("Original");
                chest.func_70299_a(2, inserted);
                extracted = chest.func_70298_a(3, 2);
                own.func_70299_a(3, extracted);
                remote.field_77994_a--;
                local.field_77994_a--;
                localStock.capture();
                edgeStock.capture();
            }
            // A direct call to the public reload API must respect the original boundary.
            // Keep the allowed request pending through the subsequent resize and restart.
            func_145831_w().func_147446_b(EDGE, queueLevel + 32, Z, delayed, 12000, 0);
            func_145831_w().func_147464_a(field_145851_c, queueLevel, Z, delayed, 60);
            System.out.println("GP3D machine queued x=" + field_145851_c + " y=" + queueLevel);
            queueLevel = 0;
        }
    }

    private static void check(boolean result, String action)
    {
        if (!result) throw new AssertionError("GP3D failed " + action);
    }

    static void verify(WorldServer world, boolean restart, boolean pending)
    {
        List<?> ticks = world.func_72920_a(world.func_72938_d(EDGE, Z), false);
        for (int x : new int[]{EDGE - 2, EDGE + 2})
        {
            int y = level(x, restart);
            boolean loadQueued = ticks != null && ticks.contains(new NextTickListEntry(EDGE, y + 32, Z, delayed));
            check(loadQueued == initiallyTogether(x, restart), "direct load queue from " + x + "," + y);
            boolean queued = ticks != null && ticks.contains(new NextTickListEntry(x, y, Z, delayed));
            check(queued == pending, "scheduled update at " + x + "," + y);
            check(world.func_147439_a(x, y + 1, Z) == (pending ? Blocks.field_150350_a : Blocks.field_150340_R),
                    "local callback marker at " + x + "," + y);
            // Shrinking the claim releases X=36. Expanding it brings that column back inside.
            boolean allowed = !pending && (restart ? x < EDGE : x > EDGE);
            check(world.func_147439_a(EDGE, y, Z) == (allowed ? Blocks.field_150340_R : Blocks.field_150348_b),
                    "remote write from " + x + "," + y);
            ItemStack stack = ((IInventory) world.func_147438_o(EDGE, y + 1, Z)).func_70301_a(0);
            check(stack != null && stack.func_77973_b() == Items.field_151045_i && stack.field_77994_a == (allowed ? 1 : 2),
                    "remote stack from " + x + "," + y);
            if (!pending && initiallyTogether(x, restart))
            {
                IInventory remote = (IInventory) world.func_147438_o(EDGE, y + 1, Z);
                IInventory own = (IInventory) world.func_147438_o(x, y + 2, Z);
                check(own.func_70301_a(1).field_77994_a == 3, "permitted retained stack after resize");
                check(remote.func_70301_a(1).field_77994_a == 4, "protected retained stack after resize");
                ItemStack inserted = remote.func_70301_a(2);
                check(inserted.field_77994_a == 7 && "Original".equals(inserted.func_82833_r()), "inserted stack after resize");
                check(remote.func_70301_a(3) == null && own.func_70301_a(3).field_77994_a == 1, "extracted stack after resize");
                Source source = (Source) world.func_147438_o(x, 4, Z);
                RetainedInventories.verify(world, x, Z, restart, source.localStock == null, true);
                RetainedInventories.verify(world, EDGE, Z, restart, source.edgeStock == null, false);
                System.out.println("GP3D retained stack count, name and extraction checks passed x=" + x);
            }
        }
    }
}

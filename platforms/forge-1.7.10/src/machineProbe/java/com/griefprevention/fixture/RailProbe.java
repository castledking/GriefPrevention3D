package com.griefprevention.fixture;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityMinecartHopper;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.inventory.IInventory;
import net.minecraft.world.World;

/** Test-only. The server moves the carts and processes their pickups on ordinary world ticks. */
public final class RailProbe
{
    private final World world;
    private final boolean hybrid;
    private int ticks;

    private RailProbe(World world, boolean hybrid)
    {
        this.world = world;
        this.hybrid = hybrid;
    }

    static void start(World world, boolean hybrid)
    {
        RailProbe probe = new RailProbe(world, hybrid);
        probe.tracks(false);
        FMLCommonHandler.instance().bus().register(probe);
    }

    static void persisted(World world, boolean hybrid)
    {
        new RailProbe(world, hybrid).tracks(true);
        System.out.println("GP3D rail pickups persisted");
    }

    @SubscribeEvent public void tick(TickEvent.WorldTickEvent event)
    {
        if (event.world != world || event.phase != TickEvent.Phase.END || ++ticks != 14) return;
        tracks(true);
        System.out.println("GP3D moving hopper rail pickups passed");
        FMLCommonHandler.instance().bus().unregister(this);
    }

    private void tracks(boolean inspect)
    {
        // The claim ends at x=4 on Forge and starts at x=3 on the hybrids.
        // Cart and stack start in the same block. The first tick moves the cart
        // into the next block, with the stack still in its pickup box.
        int z = hybrid ? 8 : 2;
        track(80, z, hybrid ? 3 : 5, false, false, inspect);
        track(84, z, hybrid ? 9 : 1, false, true, inspect);   // same claim
        track(88, z, hybrid ? 18 : 10, false, true, inspect); // wilderness

        // The track runs below a protected floor at Y=6. On the hybrids
        // this is a child of another claim. On Forge it is a 3D claim.
        track(5, 5, 21, true, false, inspect);
        track(6, 9, 22, true, true, inspect);
        track(5, 9, 16, true, true, inspect);
    }

    private void track(int y, int z, int edge, boolean chest, boolean allowed, boolean inspect)
    {
        int direction = hybrid && !chest ? -1 : 1;
        double start = edge - direction * 0.05;
        if (!inspect)
        {
            // Ordinary east-west rails, then two unpowered brakes to keep the
            // carts on the track until the server saves and reloads the world.
            for (int i = -1; i <= 3; i++)
            {
                int x = (int) Math.floor(start) + i * direction;
                world.func_147449_b(x, y - 1, z, Blocks.field_150348_b);
                Block rail = i < 2 ? Blocks.field_150448_aq : Blocks.field_150318_D;
                world.func_147465_d(x, y, z, rail, 1, 3);
            }
            EntityMinecartHopper cart = new EntityMinecartHopper(world);
            cart.func_70107_b(start, y + 0.5, z + 0.5);
            cart.field_70159_w = direction * 0.29;
            if (!world.func_72838_d(cart)) throw new AssertionError("Rail cart spawn " + y);
            if (chest)
            {
                world.func_147449_b(edge, y + 1, z, Blocks.field_150486_ae);
                IInventory source = (IInventory) world.func_147438_o(edge, y + 1, z);
                source.func_70299_a(0, new ItemStack(Items.field_151045_i, 1));
            }
            else
            {
                EntityItem drop = new EntityItem(world, start, y + 0.25, z + 0.5, new ItemStack(Items.field_151045_i, 3));
                drop.field_70159_w = drop.field_70181_x = drop.field_70179_y = 0;
                if (!world.func_72838_d(drop)) throw new AssertionError("Rail drop spawn " + y);
            }
            return;
        }
        int cars = 0, stored = 0, remaining = 0;
        double distance = 0;
        for (Object obj : world.field_72996_f)
        {
            Entity entity = (Entity) obj;
            if (entity.field_70128_L || Math.floor(entity.field_70163_u) != y || Math.floor(entity.field_70161_v) != z)
                continue;
            if (entity instanceof EntityMinecartHopper)
            {
                EntityMinecartHopper cart = (EntityMinecartHopper) entity;
                cars++;
                distance = direction * (cart.field_70165_t - edge);
                for (int i = 0; i < cart.func_70302_i_(); ++i) stored += diamonds(cart.func_70301_a(i));
            }
            else if (!chest && entity instanceof EntityItem)
            {
                if (Math.floor(entity.field_70165_t) != Math.floor(start)) throw new AssertionError("Drop moved " + y);
                remaining += diamonds(((EntityItem) entity).func_92059_d());
            }
        }
        if (chest)
        {
            IInventory source = (IInventory) world.func_147438_o(edge, y + 1, z);
            for (int i = 0; i < source.func_70302_i_(); ++i) remaining += diamonds(source.func_70301_a(i));
        }
        int total = chest ? 1 : 3;
        String result = "rail x=" + edge + " y=" + y + " cars=" + cars + " past edge=" + distance
                + " stored=" + stored + (chest ? " chest=" : " ground=") + remaining;
        System.out.println("GP3D " + result);
        if (cars != 1 || distance < 0.5 || distance >= 3 || stored != (allowed ? total : 0) || remaining != (allowed ? 0 : total))
            throw new AssertionError(result);
    }

    private static int diamonds(ItemStack stack)
    {
        if (stack == null) return 0;
        if (stack.func_77973_b() != Items.field_151045_i) throw new AssertionError("Unexpected rail stack");
        return stack.field_77994_a;
    }
}

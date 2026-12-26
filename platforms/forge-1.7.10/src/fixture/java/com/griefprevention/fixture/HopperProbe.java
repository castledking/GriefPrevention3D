package com.griefprevention.fixture;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityMinecartChest;
import net.minecraft.entity.item.EntityMinecartHopper;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.World;

import static com.griefprevention.fixture.ForgeFixture.check;

/** Exercise the server's own hopper operations and inspect both ends of each transfer. */
final class HopperProbe
{
    private HopperProbe() {}

    static void boundary(World w)
    {
        hopperPush(w, 11, true);
        hopperPush(w, 2, true);
        hopperPush(w, 5, false);
        hopperDoubleChest(w, 11, true);
        hopperDoubleChest(w, 6, false); // only the far half is claimed
        hopperChestCart(w, true);
        hopperChestCart(w, false);
        for (boolean cart : new boolean[]{false, true})
        {
            hopperItems(w, cart, true);
            hopperItems(w, cart, false);
        }
        System.out.println("GP3D hopper pushes and mixed pickups passed");
    }

    static void floor(World w)
    {
        for (boolean cart : new boolean[]{true, false})
        {
            hopperPull(w, 8, 3, cart, true);  // both wilderness
            hopperPull(w, 0, 4, cart, true);  // both inside
            hopperPull(w, -2, 3, cart, false); // chest on protected floor
        }
        System.out.println("GP3D hopper and minecart pulls passed");
    }

    /** References obtained before the machine update, including vanilla's actual double chest. */
    static final class Retained
    {
        private final IInventory split, local;
        private final EntityMinecartChest cart;

        Retained(World world)
        {
            split = TileEntityHopper.func_145893_b(world, 5, 70, 0);
            local = TileEntityHopper.func_145893_b(world, 10, 70, 0);
            check(split instanceof InventoryLargeChest && local instanceof InventoryLargeChest, "cached double chests");
            cart = new EntityMinecartChest(world, -4.5, 80, 0.5);
            cart.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        }

        void tick()
        {
            insert(split, false);
            insert(local, true);
            // Floor the negative X coordinate. This same handle must lose access and
            // regain it when the cart crosses into the protected block and back.
            ItemStack original = cart.func_70301_a(0);
            check(original != null, "cart outside negative edge");
            cart.func_70107_b(-3.5, 80, 0.5);
            check(cart.func_70301_a(0) == null && cart.func_70298_a(0, 1) == null, "cart inside negative edge");
            insert(cart, false);
            cart.func_70107_b(-4.5, 80, 0.5);
            check(cart.func_70301_a(0) == original && original.field_77994_a == 1, "cart contents after return");
            insert(cart, true);
            check(original.field_77994_a == 2, "permitted cart stack merge");
            System.out.println("GP3D retained double chest and moving cart passed");
        }
    }

    static void persisted(World w)
    {
        for (int x : new int[]{4, 5, 9, 10})
        {
            // The allowed hopper and retained wrapper each deposited one stone in the same slot.
            IInventory half = (IInventory) w.func_147438_o(x, 70, 0);
            ItemStack stack = half.func_70301_a(0);
            check(x == 9 ? stack != null && stack.field_77994_a == 2 : stack == null, "retained chest half " + x);
        }
        for (int x : new int[]{2, 7})
        {
            IInventory chest = (IInventory) w.func_147438_o(x, 4, 0);
            check((chest.func_70301_a(0) != null) == (x == 7), "hopper API insertion " + x);
        }
        for (int x : new int[]{2, 5, 11})
        {
            IInventory hopper = (IInventory) w.func_147438_o(x, 50, 0);
            IInventory chest = (IInventory) w.func_147438_o(x - 1, 50, 0);
            check((hopper.func_70301_a(0) != null) == (x == 5) && (chest.func_70301_a(0) == null) == (x == 5),
                    "hopper push persisted " + x);
        }
    }

    static void released(World w)
    {
        // Once the claim is deleted the very same hopper should resume on its own.
        IInventory hopper = (IInventory) w.func_147438_o(5, 50, 0);
        IInventory chest = (IInventory) w.func_147438_o(4, 50, 0);
        check(hopper.func_70301_a(0) == null && chest.func_70301_a(0) != null, "hopper resumed after deletion");
    }

    static void insert(IInventory inventory, boolean allowed)
    {
        ItemStack stack = new ItemStack(Blocks.field_150348_b);
        ItemStack remaining = TileEntityHopper.func_145889_a(inventory, stack, -1);
        check(allowed ? remaining == null : remaining == stack && stack.field_77994_a == 1,
                "cached hopper API insertion, allowed=" + allowed);
    }

    private static void hopperPush(World w, int x, boolean allowed)
    {
        // Direct updates can also be called outside the scheduled tile tick.
        w.func_147449_b(x - 1, 50, 0, Blocks.field_150486_ae);
        w.func_147465_d(x, 50, 0, Blocks.field_150438_bZ, 4, 2);
        TileEntityHopper hopper = (TileEntityHopper) w.func_147438_o(x, 50, 0);
        IInventory chest = (IInventory) w.func_147438_o(x - 1, 50, 0);
        hopper.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        boolean pushed = hopper.func_145887_i();
        check(pushed == allowed && (hopper.func_70301_a(0) == null) == allowed
                && (chest.func_70301_a(0) != null) == allowed, "hopper push at " + x);
    }

    private static void hopperPull(World w, int x, int y, boolean cart, boolean allowed)
    {
        int z = cart ? 2 : -2;
        w.func_147449_b(x, y + 1, z, Blocks.field_150486_ae);
        IInventory chest = (IInventory) w.func_147438_o(x, y + 1, z);
        chest.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        IInventory hopper;
        boolean pulled;
        if (cart)
        {
            EntityMinecartHopper minecart = new EntityMinecartHopper(w);
            minecart.func_70107_b(x + 0.5, y + 0.1, z + 0.5);
            hopper = minecart;
            pulled = minecart.func_96112_aD();
        }
        else
        {
            w.func_147465_d(x, y, z, Blocks.field_150438_bZ, 0, 2);
            hopper = (TileEntityHopper) w.func_147438_o(x, y, z);
            pulled = TileEntityHopper.func_145891_a((TileEntityHopper) hopper);
        }
        check(pulled == allowed && (hopper.func_70301_a(0) != null) == allowed
                && (chest.func_70301_a(0) == null) == allowed, (cart ? "minecart" : "hopper") + " pull at " + x + "," + y);
    }

    private static void hopperChestCart(World w, boolean allowed)
    {
        int y = allowed ? 62 : 65;
        w.func_147465_d(5, y, 0, Blocks.field_150438_bZ, 0, 2);
        TileEntityHopper hopper = (TileEntityHopper) w.func_147438_o(5, y, 0);
        EntityMinecartChest chest = new EntityMinecartChest(w);
        chest.func_70107_b(allowed ? 5.5 : 4.9, y + 1.1, 0.5);
        chest.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        check(w.func_72838_d(chest) && TileEntityHopper.func_145893_b(w, 5, y + 1, 0) == chest,
                "chest cart intersects hopper search box");
        check(TileEntityHopper.func_145891_a(hopper) == allowed && (hopper.func_70301_a(0) != null) == allowed
                && (chest.func_70301_a(0) == null) == allowed, "chest cart pull, allowed=" + allowed);
    }

    private static void hopperDoubleChest(World w, int x, boolean allowed)
    {
        w.func_147449_b(x - 2, 70, 0, Blocks.field_150486_ae);
        w.func_147449_b(x - 1, 70, 0, Blocks.field_150486_ae);
        IInventory combined = TileEntityHopper.func_145893_b(w, x - 1, 70, 0);
        check(combined != null && combined.func_70302_i_() == 54, "joined chest at " + x);
        w.func_147465_d(x, 70, 0, Blocks.field_150438_bZ, 4, 2);
        TileEntityHopper hopper = (TileEntityHopper) w.func_147438_o(x, 70, 0);
        hopper.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        check(hopper.func_145887_i() == allowed && (hopper.func_70301_a(0) == null) == allowed
                && (combined.func_70301_a(0) != null) == allowed, "combined chest push at " + x);
    }

    private static void hopperItems(World w, boolean cart, boolean foreignFirst)
    {
        // Both drops overlap the actual vanilla collection bounds. Only the one in
        // wilderness should move, regardless of the order returned by the world.
        int z = cart ? 2 : -2;
        int y = foreignFirst ? 55 : 58;
        double height = y + (cart ? 0.25 : 1.1);
        EntityItem foreign = new EntityItem(w, 4.95, height, z + 0.5, new ItemStack(Blocks.field_150348_b));
        EntityItem local = new EntityItem(w, 5.6, height, z + 0.5, new ItemStack(Blocks.field_150340_R));
        check(w.func_72838_d(foreignFirst ? foreign : local) && w.func_72838_d(foreignFirst ? local : foreign),
                "spawn hopper drops");
        IInventory hopper;
        if (cart)
        {
            EntityMinecartHopper minecart = new EntityMinecartHopper(w);
            minecart.func_70107_b(5.5, y + 0.1, z + 0.5);
            hopper = minecart;
            minecart.func_96112_aD();
        }
        else
        {
            w.func_147465_d(5, y, z, Blocks.field_150438_bZ, 0, 2);
            hopper = (TileEntityHopper) w.func_147438_o(5, y, z);
            TileEntityHopper.func_145891_a((TileEntityHopper) hopper);
        }
        check(!foreign.field_70128_L && local.field_70128_L && hopper.func_70301_a(0) != null,
                (cart ? "minecart" : "hopper") + " mixed pickup, foreign first=" + foreignFirst);
        // A caller may supply the item directly, without running either search.
        check(!TileEntityHopper.func_145898_a(hopper, foreign) && !foreign.field_70128_L
                && hopper.func_70301_a(1) == null, "direct pickup across boundary");
        EntityItem next = new EntityItem(w, 5.75, height, z + 0.5, new ItemStack(Blocks.field_150348_b));
        check(TileEntityHopper.func_145898_a(hopper, next) && next.field_70128_L
                && hopper.func_70301_a(1) != null, "direct wilderness pickup");
        foreign.func_70106_y();
    }
}

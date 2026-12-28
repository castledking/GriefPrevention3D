package com.griefprevention.fixture;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.vehicle.ChestMinecartEntity;
import net.minecraft.entity.vehicle.HopperMinecartEntity;
import net.minecraft.entity.vehicle.InventoryMinecartEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

import java.util.List;

import static com.griefprevention.fixture.Blocks.byId;
import static com.griefprevention.fixture.Blocks.get;
import static com.griefprevention.fixture.Blocks.put;

/** A stationary machine keeps live stacks while vanilla moves the carts on level tracks. */
final class RailMachine extends BlockEntity
{
    // X=11 is the last claimed column. Travel out, in, within the claim and within wilderness.
    private static final int[] START = {11, 12, 8, 15};
    private final InventoryMinecartEntity cart;
    private final int direction;
    private ItemStack read, inserted;
    private int ticks;

    @SuppressWarnings("unchecked")
    static void start(World world)
    {
        for (int row = 0; row < START.length; row++)
            for (int z : new int[]{107, 109})
                world.blockEntities.add(new RailMachine(world, row, z));
    }

    private RailMachine(World world, int row, int z)
    {
        this.world = world;
        x = START[row];
        y = 30 + 4 * row;
        this.z = z;
        direction = row % 2 == 0 ? 1 : -1;
        // Two unpowered rails brake the cart beyond the edge for the restart check.
        for (int step = -1; step <= 3; step++)
        {
            int tx = x + direction * step;
            put(world, tx, y - 1, z, 1, 0);
            put(world, tx, y + 1, z, 0, 0);
            put(world, tx, y, z, step < 2 ? 66 : 27, 1);
        }
        double start = x + .5 + direction * .45;
        cart = z == 107 ? new ChestMinecartEntity(world, start, y + .5, z + .5)
                : new HopperMinecartEntity(world, start, y + .5, z + .5);
        if (cart instanceof HopperMinecartEntity) ((HopperMinecartEntity) cart).setTransferCooldown(12000);
        cart.setItem(0, new ItemStack(byId(1), 7));
        if (!world.addEntity(cart)) throw new AssertionError("Moving cart spawn");
    }

    @Override public void tick()
    {
        if (++ticks == 1)
        {
            if (Math.floor(cart.x) != x) throw new AssertionError("Unexpected cart start " + cart.x);
            read = cart.getItem(0);
            inserted = new ItemStack(byId(35), 5);
            cart.setItem(1, inserted);
            cart.velocityX = direction * .29;
        }
        if (ticks == 15)
        {
            if (Math.floor(cart.x) != x + 2 * direction) throw new AssertionError("Unexpected cart stop " + cart.x);
            // No slot methods on this tick. Denied references must already be detached.
            read.size -= 2;
            inserted.setDamage(4);
            markRemoved();
        }
    }

    static void verify(World world)
    {
        for (int row = 0; row < START.length; row++)
        {
            int x = START[row] + (row % 2 == 0 ? 2 : -2), y = 30 + 4 * row;
            for (int z : new int[]{107, 109})
            {
                List<?> found = world.getEntitiesOfType(InventoryMinecartEntity.class, Box.of(x, y, z, x + 1, y + 1, z + 1));
                if (found.size() != 1 || get(world, x, y, z) != 27) throw new AssertionError("Missing cart or brake");
                InventoryMinecartEntity cart = (InventoryMinecartEntity) found.get(0);
                if (cart.getClass() != (z == 107 ? ChestMinecartEntity.class : HopperMinecartEntity.class)
                        || Math.floor(cart.x) != x || Math.floor(cart.y) != y || Math.floor(cart.z) != z
                        || cart.removed || cart.velocityX != 0) throw new AssertionError("Unexpected cart at " + cart.x);
                ItemStack stone = cart.getItem(0), wool = cart.getItem(1);
                boolean local = row >= 2;
                if (stone == null || wool == null || stone.getItem() != new ItemStack(byId(1)).getItem()
                        || stone.size != (local ? 5 : 7) || wool.getItem() != new ItemStack(byId(35)).getItem()
                        || wool.size != 5 || wool.getDamage() != (local ? 4 : 0))
                    throw new AssertionError("Rolling cart at " + x + "," + y + "," + z + ": " + stone + ", " + wool);
                for (int slot = 2; slot < cart.getSize(); slot++)
                    if (cart.getItem(slot) != null) throw new AssertionError("Unexpected item in cart");
            }
        }
        System.out.println("[GP3D test] Verified 8 rolling storage carts");
    }
}

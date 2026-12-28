package com.griefprevention.fixture;

import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.fluids.TileFluidHandler;
import net.minecraft.entity.item.EntityMinecartChest;
import net.minecraft.entity.item.EntityMinecartContainer;
import net.minecraft.entity.item.EntityMinecartHopper;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraft.world.World;

/** Keep both a slot read and a deposited stack between two real machine ticks. */
final class RetainedInventories
{
    private static final String[] BLOCKS = {"hopper", "dropper", "dispenser", "furnace", "brewing_stand", "beacon"};
    private final IInventory[] targets = new IInventory[BLOCKS.length + 2];
    private final ItemStack[] reads = new ItemStack[targets.length];
    private final ItemStack[] writes = new ItemStack[targets.length];

    private static final ForgeDirection FACE = ForgeDirection.UP;
    private static Block tank;
    private final IFluidHandler cached;

    public static final class TestTank extends TileFluidHandler {}

    static void register()
    {
        tank = new BlockContainer(Material.field_151576_e)
        {
            @Override public TileEntity func_149915_a(World world, int meta) { return new TestTank(); }
        }.func_149663_c("gp3d_test_tank");
        GameRegistry.registerBlock(tank, "gp3d_test_tank");
        GameRegistry.registerTileEntity(TestTank.class, "gp3d_test_tank");
    }

    private static int y(boolean restart, int i)
    {
        return (restart ? 150 : 110) + 4 * i;
    }

    RetainedInventories(World world, int x, int z, boolean restart)
    {
        int tankY = y(restart, targets.length);
        world.func_147449_b(x, tankY, z, tank);
        cached = (IFluidHandler) world.func_147438_o(x, tankY, z);
        // Leave a gap above and below every hopper. No fuel, redstone or recipes.
        for (int i = 0; i < BLOCKS.length; i++)
        {
            world.func_147449_b(x, y(restart, i), z, Block.func_149684_b("minecraft:" + BLOCKS[i]));
            targets[i] = (IInventory) world.func_147438_o(x, y(restart, i), z);
        }
        // Park the carts on unpowered rails. Only the claim boundary should move.
        for (int i = BLOCKS.length; i < targets.length; i++)
        {
            int height = y(restart, i);
            world.func_147449_b(x, height - 1, z, Blocks.field_150348_b);
            world.func_147465_d(x, height, z, Blocks.field_150318_D, 1, 3);
            EntityMinecartContainer cart = i == BLOCKS.length ? new EntityMinecartChest(world) : new EntityMinecartHopper(world);
            cart.func_70107_b(x + .5, height + .5, z + .5);
            if (!world.func_72838_d(cart)) throw new AssertionError("Failed to spawn retained inventory cart");
            targets[i] = cart;
        }
        for (IInventory target : targets) target.func_70299_a(0, new ItemStack(Items.field_151045_i));
    }

    void capture()
    {
        if (cached.fill(FACE, new FluidStack(FluidRegistry.WATER, 700), true) != 700)
            throw new AssertionError("Could not fill the initial tank");
        for (int i = 0; i < targets.length; i++)
        {
            reads[i] = targets[i].func_70301_a(0);
            reads[i].func_151001_c("Before");
            if (targets[i].func_70302_i_() < 2) continue;
            writes[i] = new ItemStack(Items.field_151045_i, 5);
            targets[i].func_70299_a(1, writes[i]);
        }
    }

    void mutate()
    {
        // Reuse the handler after the resize, without looking up its tile again.
        cached.drain(FACE, 300, true);
        cached.fill(FACE, new FluidStack(FluidRegistry.WATER, 100), true);
        for (ItemStack stack : reads) stack.func_151001_c("After");
        for (ItemStack stack : writes) if (stack != null) stack.field_77994_a--;
    }

    private static IInventory cart(World world, int x, int y, int z)
    {
        for (Object obj : world.field_72996_f)
        {
            if (!(obj instanceof EntityMinecartContainer)) continue;
            EntityMinecartContainer cart = (EntityMinecartContainer) obj;
            if (!cart.field_70128_L && Math.floor(cart.field_70165_t) == x
                    && Math.floor(cart.field_70163_u) == y && Math.floor(cart.field_70161_v) == z) return cart;
        }
        throw new AssertionError("Missing parked cart at " + x + "," + y + "," + z);
    }

    static void verify(World world, int x, int z, boolean restart, boolean loaded, boolean allowed)
    {
        IFluidHandler fluid = (IFluidHandler) world.func_147438_o(x, y(restart, BLOCKS.length + 2), z);
        FluidStack contents = fluid.drain(FACE, 1000, false);
        if (contents == null || contents.amount != (allowed ? 500 : 700))
            throw new AssertionError("GP3D retained fluid mismatch x=" + x + " amount=" + (contents == null ? 0 : contents.amount));
        System.out.println("GP3D retained fluid passed x=" + x + " amount=" + contents.amount + " allowed=" + allowed);
        int total = 0;
        StringBuilder failed = new StringBuilder();
        for (int i = 0; i < BLOCKS.length + 2; i++)
        {
            int height = y(restart, i);
            IInventory target = i < BLOCKS.length ? (IInventory) world.func_147438_o(x, height, z) : cart(world, x, height, z);
            // Beacon payment is a transient slot. The other inventories persist in the world.
            if (loaded && target instanceof TileEntityBeacon) continue;
            total++;
            ItemStack read = target.func_70301_a(0);
            boolean named = read != null && (allowed ? "After" : "Before").equals(read.func_82833_r());
            boolean counted = target.func_70302_i_() < 2 || target.func_70301_a(1) != null
                    && target.func_70301_a(1).field_77994_a == (allowed ? 4 : 5);
            if (!named || !counted) failed.append(" ").append(target.getClass().getSimpleName());
        }
        if (failed.length() != 0) throw new AssertionError("GP3D retained item mismatch x=" + x + failed);
        System.out.println("GP3D retained inventories passed x=" + x + " count=" + total + " allowed=" + allowed);
    }
}

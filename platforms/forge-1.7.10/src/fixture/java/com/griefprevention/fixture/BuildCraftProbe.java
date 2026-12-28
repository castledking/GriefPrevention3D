package com.griefprevention.fixture;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.fluids.IFluidTank;

/** Operates the installed BuildCraft tanks. No BuildCraft implementation ships with this fixture. */
final class BuildCraftProbe
{
    private static final ForgeDirection SIDE = ForgeDirection.UP;

    private static FluidStack water(int amount) { return new FluidStack(FluidRegistry.WATER, amount); }

    // Composite tank info can obscure which physical tile holds the water.
    private static IFluidTank storage(TileEntity tile)
    {
        try
        {
            if (!"buildcraft.factory.TileTank".equals(tile.getClass().getName()))
                throw new AssertionError("Unexpected tank " + tile);
            return (IFluidTank) tile.getClass().getField("tank").get(tile);
        }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static Block tankBlock()
    {
        try { return (Block) Class.forName("buildcraft.BuildCraftFactory").getField("tankBlock").get(null); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static int amount(FluidStack stack) { return stack == null ? 0 : stack.amount; }

    private final IFluidHandler cached;
    private final boolean allowed;
    private int ticks;
    private boolean valid;

    private BuildCraftProbe(TileEntity tile, boolean allowed)
    {
        cached = (IFluidHandler) tile;
        this.allowed = allowed;
    }

    void tick()
    {
        if (++ticks == 1)
        {
            int estimate = cached.fill(SIDE, water(600), false);
            int added = cached.fill(SIDE, water(600), true);
            int simulated = amount(cached.drain(SIDE, 250, false));
            int removed = amount(cached.drain(SIDE, 250, true));
            int matched = amount(cached.drain(SIDE, water(100), true));
            String actual = estimate + "/" + added + "/" + simulated + "/" + removed + "/" + matched;
            System.out.println("GP3D BuildCraft cached allowed=" + allowed + " amounts=" + actual);
            valid = actual.equals(allowed ? "600/600/250/250/100" : "0/0/0/0/0");
        }
        if (ticks == 25) System.out.println("GP3D BuildCraft settled allowed=" + allowed);
    }

    static void run(World world, Block machine, String phase)
    {
        // Claim at X/Z -2..2 and Y 4..8. Two claimed tanks, two wilderness tanks,
        // then one on each side of the claim ceiling.
        for (int x : new int[]{1, 5, 0})
        {
            int y = x == 1 ? 6 : 8;
            boolean allowed = x != 0;
            if ("prepare".equals(phase))
            {
                for (int z = -2; z <= 2; z++)
                {
                    world.func_147449_b(x, y, z, tankBlock());
                    world.func_147449_b(x, y + 1, z, z == 2 ? machine : tankBlock());
                    TileEntity lower = world.func_147438_o(x, y, z);
                    TileEntity upper = world.func_147438_o(x, y + 1, z);
                    if (z == 2)
                    {
                        storage(lower).fill(water(1000), true);
                        ((ForgeFixture.Machine) upper).fluids = new BuildCraftProbe(lower, allowed);
                        continue;
                    }
                    IFluidHandler top = (IFluidHandler) upper;
                    IFluidHandler bottom = (IFluidHandler) lower;
                    // Warm the mod's own neighbor cache outside a machine update.
                    top.getTankInfo(SIDE);
                    bottom.getTankInfo(SIDE);
                    switch (z)
                    {
                        case -2: storage(upper).fill(water(2000), true); break; // Gravity only.
                        case -1: top.fill(SIDE, water(3000), true); break;
                        case 0:
                            storage(lower).fill(water(4000), true);
                            top.drain(SIDE, 1000, true);
                            break;
                        case 1:
                            storage(lower).fill(water(15000), true);
                            bottom.fill(SIDE, water(3000), true);
                            break;
                    }
                }
                continue;
            }
            StringBuilder counts = new StringBuilder();
            for (int z = -2; z <= 2; z++)
            {
                if (z != -2) counts.append(' ');
                counts.append(storage(world.func_147438_o(x, y, z)).getFluidAmount());
                if (z != 2) counts.append('/').append(storage(world.func_147438_o(x, y + 1, z)).getFluidAmount());
            }
            String expected = allowed ? "2000/0 3000/0 3000/0 16000/2000 1250"
                    : "0/2000 0/3000 4000/0 16000/0 1000";
            System.out.println("GP3D BuildCraft " + phase + " x=" + x + " amounts=" + counts);
            ForgeFixture.check(expected.contentEquals(counts), "BuildCraft " + phase + " expected " + expected);
            if ("live".equals(phase))
                ForgeFixture.check(((ForgeFixture.Machine) world.func_147438_o(x, y + 1, 2)).fluids.valid, "cached transfer");
        }
    }
}

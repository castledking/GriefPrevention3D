package com.griefprevention.fixture;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.fluids.FluidStack;

import net.minecraftforge.common.util.ForgeDirection;

/** Actual BuildCraft wooden extraction and stone transport pipes, without a compile-time mod dependency. */
final class BuildCraftPipes
{
    private static ForgeChunkManager.Ticket ticket;
    private final int x, y, z, step;
    private final boolean fluid;
    private final String section;

    private BuildCraftPipes(boolean fluid, int x, int y, int z, int step, String section)
    {
        this.fluid = fluid;
        this.x = x;
        this.y = y;
        this.z = z;
        this.step = step;
        this.section = section;
    }

    private void place(World world, int index, String material) throws ReflectiveOperationException
    {
        Class<?> transport = Class.forName("buildcraft.BuildCraftTransport");
        Class<?> block = Class.forName("buildcraft.transport.BlockGenericPipe");
        Object item = transport.getField((fluid ? "pipeFluids" : "pipeItems") + material).get(null);
        Object pipe = block.getMethod("createPipe", Item.class).invoke(null, item);
        Object placed = block.getMethod("placePipe", Class.forName("buildcraft.transport.Pipe"), World.class,
                int.class, int.class, int.class, Block.class, int.class, EntityPlayer.class, ForgeDirection.class)
                .invoke(null, pipe, world, x, y, z + index * step, transport.getField("genericPipeBlock").get(null),
                        0, null, ForgeDirection.UP);
        ForgeFixture.check(Boolean.TRUE.equals(placed), "place " + material + " pipe");
    }

    private int amount(TileEntity tile)
    {
        return fluid ? BuildCraftProbe.storage(tile).getFluidAmount() : ForgeFixture.diamonds((IInventory) tile);
    }

    private static Object transport(TileEntity tile) throws ReflectiveOperationException
    {
        Object pipe = tile.getClass().getField("pipe").get(tile);
        return pipe.getClass().getField("transport").get(pipe);
    }

    private int contents(TileEntity tile) throws ReflectiveOperationException
    {
        Object transport = transport(tile);
        int total = 0;
        if (fluid)
        {
            // The UNKNOWN section holds the fluid at the center of the pipe.
            for (ForgeDirection face : ForgeDirection.values())
            {
                FluidStack stack = (FluidStack) transport.getClass().getMethod("getStack", ForgeDirection.class)
                        .invoke(transport, face);
                if (stack != null) total += stack.amount;
            }
        }
        else
        {
            for (Object item : (Iterable<?>) transport.getClass().getField("items").get(transport))
            {
                ItemStack stack = (ItemStack) item.getClass().getMethod("getItemStack").invoke(item);
                ForgeFixture.check(stack.func_77973_b() == Items.field_151045_i, "unexpected item in pipe");
                total += stack.field_77994_a;
            }
        }
        return total;
    }

    private boolean line(World world, String phase) throws ReflectiveOperationException
    {
        return line(world, phase, true);
    }

    private boolean line(World world, String phase, boolean log) throws ReflectiveOperationException
    {
        int end = z + 3 * step;
        if ("prepare".equals(phase))
        {
            Block block = fluid ? BuildCraftProbe.tankBlock() : Blocks.field_150486_ae;
            world.func_147449_b(x, y, z, block);
            world.func_147449_b(x, y, end, block);
            TileEntity source = world.func_147438_o(x, y, z);
            if (fluid) BuildCraftProbe.storage(source).fill(BuildCraftProbe.water(100), true);
            else ((IInventory) source).func_70299_a(0, new ItemStack(Items.field_151045_i, 3));
            place(world, 2, "Stone");
            place(world, 1, "Wood");
            return true;
        }
        TileEntity wood = world.func_147438_o(x, y, z + step);
        TileEntity stone = world.func_147438_o(x, y, z + 2 * step);
        String label = "GP3D pipes " + phase + (fluid ? " water " : " diamonds ") + section;
        if ("power".equals(phase))
        {
            Object received = wood.getClass().getMethod("receiveEnergy", ForgeDirection.class, int.class, boolean.class)
                    .invoke(wood, ForgeDirection.UP, 1000, false);
            System.out.println(label + " energy=" + received + " orientation=" + wood.func_145832_p());
            return true;
        }
        TileEntity from = world.func_147438_o(x, y, z);
        boolean blocked = "blocked".equals(phase);
        boolean removed = "removed-middle".equals(section) && !"restart".equals(phase);
        ForgeFixture.check((from == null) == removed, "source inventory at " + label);
        int source = removed ? 0 : amount(from);
        int destination = amount(world.func_147438_o(x, y, end));
        int initial = fluid ? 100 : 3;
        boolean reopened = section.startsWith("delete-") && !blocked;
        boolean allowed = section.endsWith("local") || section.equals("wilderness") || reopened;
        int woodCount = contents(wood), stoneCount = contents(stone);
        if (log) System.out.println(label + " source=" + source + " wood=" + woodCount
                + " stone=" + stoneCount + " destination=" + destination);
        if (source + woodCount + stoneCount + destination != initial) return false;
        if (allowed) return destination == initial;
        if (destination != 0) return false;
        // A reversed item may still be on its way back at the mid-run check.
        if (blocked && !fluid && section.startsWith("resize-")) return stoneCount == 0;
        if (removed || ("full-middle".equals(section) && !"restart".equals(phase))
                || section.startsWith("delete-")) return woodCount == initial;
        if (!fluid || section.endsWith("intake")) return source == initial;
        // At a denied outlet both pipes are inside the claim. BuildCraft can
        // circulate the liquid between them as the output cooldown expires.
        return section.endsWith("middle") ? woodCount == initial : woodCount + stoneCount == initial;
    }

    private static void divide(int center) throws ReflectiveOperationException
    {
        new BuildCraftClaims(center, 0).create(2);
    }

    private static BuildCraftPipes editLine(boolean fluid, int center, int y)
    {
        // All four blocks start inside the original 9x9 claim. Shrinking to
        // 5x5 cuts the two upper lines in half. Only Y=8 gets a neighbor update.
        String action = center < 0 ? "resize-" : "delete-";
        String route = y == 4 ? "local" : y == 6 ? "middle" : "refresh-middle";
        return new BuildCraftPipes(fluid, center + (fluid ? -2 : 2), y, y == 4 ? 8 : 11, 1, action + route);
    }

    private static final int[] EDIT_CENTERS = {-8, 8};
    private static final int BLOCKED_TICKS = 120;

    private static void fillChest(World world, int x, int y, int z)
    {
        IInventory full = (IInventory) world.func_147438_o(x, y, z);
        for (int slot = 0; slot < full.func_70302_i_(); slot++)
            full.func_70299_a(slot, new ItemStack(Blocks.field_150348_b, 64));
    }

    private static boolean stillFull(IInventory chest)
    {
        for (int slot = 0; slot < chest.func_70302_i_(); slot++)
        {
            ItemStack stack = chest.func_70301_a(slot);
            if (stack == null || stack.field_77994_a != 64 || stack.func_77973_b() != Item.func_150898_a(Blocks.field_150348_b))
                return false;
        }
        return true;
    }

    private int output(World world) throws ReflectiveOperationException
    {
        Object transport = transport(world.func_147438_o(x, y, z + step));
        FluidStack output = (FluidStack) transport.getClass().getMethod("getStack", ForgeDirection.class)
                .invoke(transport, ForgeDirection.SOUTH);
        return output == null ? 0 : output.amount;
    }

    private static void shrinkClaims(World world) throws ReflectiveOperationException
    {
        for (int center : EDIT_CENTERS)
        {
            for (int y : new int[]{6, 8})
            {
                BuildCraftPipes water = editLine(true, center, y);
                BuildCraftPipes items = editLine(false, center, y);
                int output = water.output(world);
                ForgeFixture.check(output > 0 && water.contents(world.func_147438_o(water.x, y, 12)) == 100,
                        "expected all water in transit at " + center);
                ForgeFixture.check(items.contents(world.func_147438_o(items.x, y, 12)) == 3,
                        "expected all diamonds in transit at " + center);
                // Keep cargo in flight until deletion. The other route has a free return path.
                if (center > 0) fillChest(world, items.x, y, 11);
                System.out.println("GP3D pipes resizing x=" + center + " y=" + y + " output=" + output + " diamonds=3");
            }
            new BuildCraftClaims(center, 10).shrink();
            for (boolean fluid : new boolean[]{false, true})
                world.func_147449_b(editLine(fluid, center, 8).x + 1, 8, 12, Blocks.field_150348_b);
        }
    }

    // On the second boot BuildCraft restores travelers asynchronously. Keep
    // the return paths blocked long enough for normal routing to run first.
    public static final class DelayedCheck
    {
        private final World world;
        private final boolean restart;
        private int ticks;
        private static boolean passed;

        private DelayedCheck(World world, boolean restart)
        {
            this.world = world;
            this.restart = restart;
            passed = false;
        }

        @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) throws ReflectiveOperationException
        {
            if (event.phase != TickEvent.Phase.END) return;
            ++ticks;
            if (!restart)
            {
                // Check both sides on every tick, so a temporary excursion
                // followed by a return cannot pass the final inventory count.
                for (int center : EDIT_CENTERS)
                    for (int y : new int[]{6, 8})
                        for (boolean fluid : new boolean[]{false, true})
                        {
                            BuildCraftPipes route = editLine(fluid, center, y);
                            ForgeFixture.check(route.line(world, "blocked", ticks == BLOCKED_TICKS),
                                    route.section + " at Y=" + y + " tick=" + ticks);
                        }
            }
            if (ticks < BLOCKED_TICKS) return;
            FMLCommonHandler.instance().bus().unregister(this);
            if (restart)
            {
                ForgeFixture.check(new BuildCraftPipes(false, -14, 6, 1, 1, "full-middle").line(world, "blocked"),
                        "full chest after restart");
                ForgeFixture.check(new BuildCraftPipes(false, -10, 6, 1, 1, "removed-middle").line(world, "blocked"),
                        "missing chest after restart");
                IInventory chest = (IInventory) world.func_147438_o(-14, 6, 1);
                ForgeFixture.check(stillFull(chest), "all source slots remained full across restart");
                chest.func_70299_a(0, null);
                world.func_147449_b(-10, 6, 1, Blocks.field_150486_ae);
                System.out.println("GP3D blocked returns reopened after " + ticks + " ticks");
            }
            else
            {
                new BuildCraftClaims(8, 10).delete();
                System.out.println("GP3D pipes deleted x=8 after " + ticks + " blocked ticks");
            }
            passed = true;
        }
    }

    // Observe the actual pipe between server ticks. A fixed delay can miss the
    // short window after output starts but before water enters the second pipe.
    public static final class MovingWater
    {
        private final World world;
        private final BuildCraftPipes line;

        private MovingWater(World world, BuildCraftPipes line)
        {
            this.world = world;
            this.line = line;
        }

        @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) throws ReflectiveOperationException
        {
            if (event.phase != TickEvent.Phase.END) return;
            TileEntity wood = world.func_147438_o(line.x, line.y, line.z + line.step);
            int output = line.output(world);
            if (output == 0) return;
            FMLCommonHandler.instance().bus().unregister(this);
            ForgeFixture.check(line.contents(wood) == 100, "water should still be in the first pipe");
            System.out.println("GP3D claim created during transport of water, output=" + output);
            shrinkClaims(world);
            FMLCommonHandler.instance().bus().register(new DelayedCheck(world, false));
            divide(-7);
            // The native client runner issues a later divide command. The
            // hybrid runner has no command barrier between power and inspection.
            if (!Loader.isModLoaded("griefprevention3d")) blockReturns(world);
            // Trigger BuildCraft's connection refresh on the tick following the edit.
            world.func_147449_b(line.x + 1, line.y, line.z + line.step, Blocks.field_150348_b);
        }
    }

    private static void blockReturns(World world) throws ReflectiveOperationException
    {
        for (int x : new int[]{-14, -12, -10})
        {
            BuildCraftPipes moving = new BuildCraftPipes(false, x, 6, 1, 1, "traveling-middle");
            int sent = moving.contents(world.func_147438_o(x, 6, 2));
            ForgeFixture.check(sent == 3, "expected three diamonds in transit at X=" + x + ", found " + sent);
        }
        fillChest(world, -14, 6, 1);
        world.func_147468_f(-10, 6, 1);
        divide(-12);
        System.out.println("GP3D claim created during transport of three diamonds per line");
    }

    static void run(World world, String phase)
    {
        // Keep these four chunks active for the entire transfer, even with no logged-in players.
        if ("prepare".equals(phase) || "resume".equals(phase))
        {
            ticket = ForgeChunkManager.requestTicket(ForgeFixture.instance, world, ForgeChunkManager.Type.NORMAL);
            ForgeFixture.check(ticket != null, "pipe chunk ticket");
            for (int cx : new int[]{-1, 0})
                for (int cz : new int[]{-1, 0})
                    ForgeChunkManager.forceChunk(ticket, new ChunkCoordIntPair(cx, cz));
        }
        if ("resume".equals(phase) || "power".equals(phase))
        {
            // The mod restores travelers into a deferred queue. Wait for actual
            // machine ticks before inspecting either the live or the reloaded world.
            ForgeFixture.Machine clock = (ForgeFixture.Machine) world.func_147438_o(1, 7, 2);
            clock.pipeTicks = "resume".equals(phase) ? BLOCKED_TICKS + 260 : 420;
            if ("resume".equals(phase))
            {
                FMLCommonHandler.instance().bus().register(new DelayedCheck(world, true));
                return;
            }
        }
        boolean ok = true;
        try
        {
            boolean nativeHost = Loader.isModLoaded("griefprevention3d");
            if ("power".equals(phase)) divide(12);
            if ("divide".equals(phase))
            {
                ForgeFixture.check(nativeHost, "expected native claim service");
                blockReturns(world);
                return;
            }
            for (int center : EDIT_CENTERS)
            {
                BuildCraftClaims claims = new BuildCraftClaims(center, 10);
                if ("prepare".equals(phase)) claims.create(4);
                else if ("power".equals(phase)) claims.checkRadius(4);
                else claims.checkRadius(center < 0 ? 2 : -1);
                for (boolean fluid : new boolean[]{false, true})
                    for (int y : new int[]{4, 6, 8})
                        ok &= editLine(fluid, center, y).line(world, phase);
            }
            // The saved claim extends from -2 through 2 on both horizontal axes and from Y=4 through 8.
            for (boolean fluid : new boolean[]{false, true})
            {
                int x = fluid ? -2 : 2;
                ok &= new BuildCraftPipes(fluid, x, 4, -2, 1, "local").line(world, phase);
                ok &= new BuildCraftPipes(fluid, 2 * x, 4, -2, 1, "wilderness").line(world, phase);
                ok &= new BuildCraftPipes(fluid, x, 6, 1, 1, "middle").line(world, phase);
                ok &= new BuildCraftPipes(fluid, x, 8, 2, 1, "intake").line(world, phase);
                ok &= new BuildCraftPipes(fluid, x, 8, 0, -1, "outlet").line(world, phase);
                ok &= new BuildCraftPipes(fluid, 12 + x, 4, -2, 1, "late-local").line(world, phase);
                ok &= new BuildCraftPipes(fluid, 12 + x, 6, 1, 1, "late-middle").line(world, phase);
                ok &= new BuildCraftPipes(fluid, 12 + x, 8, 2, 1, "late-intake").line(world, phase);
            }
            BuildCraftPipes water = new BuildCraftPipes(true, -9, 6, 1, 1, "traveling-middle");
            ok &= water.line(world, phase);
            if ("power".equals(phase)) FMLCommonHandler.instance().bus().register(new MovingWater(world, water));
            ok &= new BuildCraftPipes(true, -5, 6, -2, 1, "traveling-local").line(world, phase);
            ok &= new BuildCraftPipes(false, -14, 6, 1, 1, "full-middle").line(world, phase);
            ok &= new BuildCraftPipes(false, -12, 6, 1, 1, "traveling-middle").line(world, phase);
            ok &= new BuildCraftPipes(false, -10, 6, 1, 1, "removed-middle").line(world, phase);
        }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        for (Object entity : world.field_72996_f)
        {
            if (entity instanceof EntityItem)
            {
                EntityItem drop = (EntityItem) entity;
                if (drop.func_92059_d().func_77973_b() == Items.field_151045_i)
                {
                    ok = false;
                    System.out.println("GP3D diamond drop " + drop.func_92059_d().field_77994_a
                            + " at " + drop.field_70165_t + " " + drop.field_70163_u + " " + drop.field_70161_v);
                }
            }
        }
        if ("live".equals(phase) || "restart".equals(phase))
        {
            ForgeChunkManager.releaseTicket(ticket);
            ForgeFixture.check(DelayedCheck.passed, "missing delayed checks " + phase);
        }
        ForgeFixture.check(ok, "BuildCraft pipe transfers " + phase);
    }
}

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

import java.lang.reflect.Field;
import java.util.UUID;
import java.util.function.Consumer;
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
        boolean removed = "removed-middle".equals(section) && "live".equals(phase);
        ForgeFixture.check((from == null) == removed, "source inventory at " + label);
        int source = removed ? 0 : amount(from);
        int destination = amount(world.func_147438_o(x, y, end));
        int initial = fluid ? 100 : 3;
        boolean allowed = section.endsWith("local") || section.equals("wilderness");
        int woodCount = contents(wood), stoneCount = contents(stone);
        System.out.println(label + " source=" + source + " wood=" + woodCount + " stone=" + stoneCount + " destination=" + destination);
        if (source + woodCount + stoneCount + destination != initial) return false;
        if (allowed) return destination == initial;
        if (destination != 0) return false;
        if ("live".equals(phase) && (removed || "full-middle".equals(section))) return woodCount == initial;
        if (!fluid || section.endsWith("intake")) return source == initial;
        return !section.endsWith("middle") || stoneCount == 0;
    }

    // BuildCraft is already running and the two pipes have cached their neighbors.
    // Use the active server claim service because this server has no modded client.
    private static void divide(int center) throws ReflectiveOperationException
    {
        if (!Loader.isModLoaded("griefprevention3d"))
        {
            // The hybrid owns its claim data in the Bukkit plugin class loader.
            Class<?> bukkit = Class.forName("org.bukkit.Bukkit");
            Object plugins = bukkit.getMethod("getPluginManager").invoke(null);
            Object plugin = Class.forName("org.bukkit.plugin.PluginManager").getMethod("getPlugin", String.class)
                    .invoke(plugins, "GriefPrevention3D");
            Object store = plugin.getClass().getField("dataStore").get(plugin);
            Class<?> claim = plugin.getClass().getClassLoader().loadClass("me.ryanhamshire.GriefPrevention.Claim");
            Object world = bukkit.getMethod("getWorld", String.class).invoke(null, "world");
            Object result = store.getClass().getMethod("createClaim", Class.forName("org.bukkit.World"),
                    int.class, int.class, int.class, int.class, int.class, int.class,
                    UUID.class, claim, Long.class, Class.forName("org.bukkit.entity.Player"), boolean.class)
                    .invoke(store, world, center - 2, center + 2, 4, 8, -2, 2,
                            UUID.fromString("2046e8f1-4af6-4117-bc88-d278dbde241d"), null, null, null, true);
            ForgeFixture.check(result.getClass().getField("succeeded").getBoolean(result), "hybrid pipe claim at " + center);
            System.out.println("GP3D hybrid pipe claim at " + center);
            return;
        }
        Field field = Class.forName("com.griefprevention.forge.runtime.ForgeProtection").getDeclaredField("store");
        field.setAccessible(true);
        Object claims = field.get(null);
        Class<?> type = claims.getClass();
        String name = "PipeOwner";
        UUID id = (UUID) type.getMethod("nameId", String.class).invoke(null, name);
        type.getMethod("join", UUID.class, String.class).invoke(claims, id, name);
        try
        {
            Consumer<String> feedback = System.out::println;
            Consumer<Object> ignoreMarker = point -> {};
            Object created = type.getMethod("command", UUID.class, boolean.class, String.class,
                    int.class, int.class, int.class, String[].class, Consumer.class, Consumer.class)
                    .invoke(claims, id, false, "world", center, 4, 0, new String[]{"3d", "2", "5"}, feedback, ignoreMarker);
            ForgeFixture.check(Boolean.TRUE.equals(created), "late pipe claim");
        }
        finally { type.getMethod("quit", UUID.class).invoke(claims, id); }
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
            Object transport = transport(wood);
            FluidStack output = (FluidStack) transport.getClass().getMethod("getStack", ForgeDirection.class)
                    .invoke(transport, ForgeDirection.SOUTH);
            if (output == null || output.amount == 0) return;
            FMLCommonHandler.instance().bus().unregister(this);
            ForgeFixture.check(line.contents(wood) == 100, "water should still be in the first pipe");
            System.out.println("GP3D claim created during transport of water, output=" + output.amount);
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
        IInventory full = (IInventory) world.func_147438_o(-14, 6, 1);
        for (int slot = 0; slot < full.func_70302_i_(); slot++)
            full.func_70299_a(slot, new ItemStack(Blocks.field_150348_b, 64));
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
            clock.pipeTicks = "resume".equals(phase) ? 260 : 420;
            if ("resume".equals(phase))
            {
                // Give the blocked travelers room to return after persistence.
                ((IInventory) world.func_147438_o(-14, 6, 1)).func_70299_a(0, null);
                world.func_147449_b(-10, 6, 1, Blocks.field_150486_ae);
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
        if ("live".equals(phase) || "restart".equals(phase)) ForgeChunkManager.releaseTicket(ticket);
        ForgeFixture.check(ok, "BuildCraft pipe transfers " + phase);
    }
}

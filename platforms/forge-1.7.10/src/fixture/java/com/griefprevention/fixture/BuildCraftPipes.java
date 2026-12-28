package com.griefprevention.fixture;

import cpw.mods.fml.common.Loader;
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

    private int contents(TileEntity tile) throws ReflectiveOperationException
    {
        Object pipe = tile.getClass().getField("pipe").get(tile);
        Object transport = pipe.getClass().getField("transport").get(pipe);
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
        int source = amount(world.func_147438_o(x, y, z));
        int destination = amount(world.func_147438_o(x, y, end));
        int initial = fluid ? 100 : 3;
        boolean allowed = section.endsWith("local") || section.equals("wilderness");
        int woodCount = contents(wood), stoneCount = contents(stone);
        System.out.println(label + " source=" + source + " wood=" + woodCount + " stone=" + stoneCount + " destination=" + destination);
        if (source + woodCount + stoneCount + destination != initial) return false;
        if (allowed) return destination == initial;
        if (destination != 0) return false;
        if (!fluid || section.endsWith("intake")) return source == initial;
        return !section.endsWith("middle") || stoneCount == 0;
    }

    // BuildCraft is already running and the two pipes have cached their neighbors.
    // Use the native claim service directly because this server has no modded client.
    private static void divide(int center) throws ReflectiveOperationException
    {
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
            clock.pipeTicks = "resume".equals(phase) ? 160 : 420;
            if ("resume".equals(phase)) return;
        }
        boolean ok = true;
        try
        {
            boolean nativeHost = Loader.isModLoaded("griefprevention3d");
            if (nativeHost && "power".equals(phase)) divide(12);
            if ("divide".equals(phase))
            {
                BuildCraftPipes moving = new BuildCraftPipes(false, -12, 6, 1, 1, "traveling-middle");
                int sent = moving.contents(world.func_147438_o(-12, 6, 2));
                ForgeFixture.check(nativeHost && sent == 3, "expected three diamonds in transit, found " + sent);
                divide(-12);
                System.out.println("GP3D claim created during transport of three diamonds");
                return;
            }
            // The saved claim extends from -2 through 2 on both horizontal axes and from Y=4 through 8.
            for (boolean fluid : new boolean[]{false, true})
            {
                int x = fluid ? -2 : 2;
                ok &= new BuildCraftPipes(fluid, x, 4, -2, 1, "local").line(world, phase);
                ok &= new BuildCraftPipes(fluid, 3 * x, 4, -2, 1, "wilderness").line(world, phase);
                ok &= new BuildCraftPipes(fluid, x, 6, 1, 1, "middle").line(world, phase);
                ok &= new BuildCraftPipes(fluid, x, 8, 2, 1, "intake").line(world, phase);
                ok &= new BuildCraftPipes(fluid, x, 8, 0, -1, "outlet").line(world, phase);
                if (nativeHost)
                {
                    ok &= new BuildCraftPipes(fluid, 12 + x, 4, -2, 1, "late-local").line(world, phase);
                    ok &= new BuildCraftPipes(fluid, 12 + x, 6, 1, 1, "late-middle").line(world, phase);
                    ok &= new BuildCraftPipes(fluid, 12 + x, 8, 2, 1, "late-intake").line(world, phase);
                }
            }
            if (nativeHost)
                ok &= new BuildCraftPipes(false, -12, 6, 1, 1, "traveling-middle").line(world, phase);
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

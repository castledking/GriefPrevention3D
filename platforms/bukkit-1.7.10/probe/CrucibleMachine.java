package com.griefprevention.fixture;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityMinecartHopper;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;

import java.util.Arrays;

/** Standalone Forge 1614 diagnostic mod, loaded only for the hybrid machine test. */
@Mod(modid = "gp3dmachine", name = "GP3D machine probe", version = "1", acceptableRemoteVersions = "*")
public final class CrucibleMachine {
    private static Block machine;

    @Mod.EventHandler
    public void init(FMLPreInitializationEvent event) {
        machine = new BlockContainer(Material.field_151576_e) {
            @Override public TileEntity func_149915_a(World world, int meta) { return new Machine(); }
        }.func_149663_c("gp3d_machine");
        GameRegistry.registerBlock(machine, "gp3d_machine");
        GameRegistry.registerTileEntity(Machine.class, "gp3d_machine_tile");
        MachineProbe.register();
        QueuedProbe.register();
        RandomProbe.register();
    }

    public static void install(World world) {
        // Copying the real owner's profile must not grant a machine the connected player's trust.
        FakePlayer actor = FakePlayerFactory.get((WorldServer) world, MinecraftServer.func_71276_C()
                .func_71203_ab().func_152612_a("ClaimOwner").func_146103_bH());
        for (int x : new int[]{1, 3}) {
            boolean inside = x == 3;
            boolean broken = MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(
                    x, 4, 10, world, Blocks.field_150348_b, 0, actor));
            boolean placed = MinecraftForge.EVENT_BUS.post(new BlockEvent.PlaceEvent(
                    BlockSnapshot.getBlockSnapshot(world, x, 4, 10), Blocks.field_150348_b, actor));
            boolean used = MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent(actor,
                    PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK, x, 4, 12, 1, world));
            boolean multi = MinecraftForge.EVENT_BUS.post(new BlockEvent.MultiPlaceEvent(Arrays.asList(
                    BlockSnapshot.getBlockSnapshot(world, 1, 4, 10),
                    BlockSnapshot.getBlockSnapshot(world, x, 4, 12)), Blocks.field_150348_b, actor));
            if (broken != inside || placed != inside || used != inside || multi != inside)
                throw new AssertionError("Owner-profile machine expected cancellation=" + inside
                        + " for break/place/use/multi, got " + broken + "/" + placed + "/" + used + "/" + multi);
        }
        // Invoke the actual hybrid update outside a scheduled tile tick. Bukkit
        // must see and cancel the cross-claim transfer, even without a tile actor.
        for (int x : new int[]{2, 5, 15}) {
            world.func_147449_b(x + 1, 24, 8, Blocks.field_150486_ae);
            world.func_147465_d(x, 24, 8, Blocks.field_150438_bZ, 5, 2); // east
            TileEntityHopper hopper = (TileEntityHopper) world.func_147438_o(x, 24, 8);
            hopper.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
            boolean moved = hopper.func_145887_i();
            System.out.println("GP3D_HOPPER_UPDATE x=" + x + " moved=" + moved);
            if (moved != (x != 2)) throw new AssertionError("Hybrid hopper update at " + x);
        }
        if (!world.func_147449_b(2, 4, 10, machine)) throw new AssertionError("Machine placement failed");
        Machine source = (Machine) world.func_147438_o(2, 4, 10);
        source.foreign = new MachineProbe(world, 3, 4, 12, false);
        source.local = new MachineProbe(world, 1, 4, 12, true);
    }

    public static void delayed(World world) {
        MachineProbe.verifyDelayed(world, 1, 12);
    }

    public static void queueLive(World world) { QueuedProbe.start(world, machine, false); }

    public static void randomTicks(World world) { RandomProbe.start(world); }

    public static void randomResult(World world) { RandomProbe.verify(world, false); }

    public static void randomPersisted(World world) { RandomProbe.verify(world, true); }

    public static void queueSaved(World world) { QueuedProbe.start(world, machine, true); }

    public static void pendingLive(World world) { QueuedProbe.verify((WorldServer) world, false, true); }

    public static void pendingSaved(World world) { QueuedProbe.verify((WorldServer) world, true, true); }

    public static void completedLive(World world) { QueuedProbe.verify((WorldServer) world, false, false); }

    public static void completedSaved(World world) { QueuedProbe.verify((WorldServer) world, true, false); }

    public static void rails(World world) { RailProbe.start(world, true); }

    public static void reloadRails(World world) { RailProbe.persisted(world, true); }

    public static void carts(World world) {
        // Exercise both world searches, independently of direct helper calls.
        scan(world, false);
        scan(world, true);
        // The parent claim starts at x=20. A 3D child spans y=6..10 at x=21..26.
        for (int x : new int[]{17, 24, 21}) {
            int y = x == 24 ? 6 : 5;
            boolean allowed = x != 21;
            // Loose drops skip InventoryMoveItemEvent. Use the real pickup helper
            // with a stationary hopper and a cart directly under the same drop.
            world.func_147465_d(x, y, 8, Blocks.field_150438_bZ, 0, 2);
            pickup(world, (IInventory) world.func_147438_o(x, y, 8), x, y, allowed);
            EntityMinecartHopper pickupCart = new EntityMinecartHopper(world);
            pickupCart.func_70107_b(x + 0.5, y + 0.1, 8.5);
            pickup(world, pickupCart, x, y, allowed);
            world.func_147449_b(x, y + 1, 7, Blocks.field_150486_ae);
            IInventory chest = (IInventory) world.func_147438_o(x, y + 1, 7);
            chest.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
            EntityMinecartHopper cart = new EntityMinecartHopper(world);
            cart.func_70107_b(x + 0.5, y + 0.1, 7.5);
            boolean moved = cart.func_96112_aD();
            System.out.println("GP3D_CART_UPDATE x=" + x + " moved=" + moved);
            if (moved != allowed || (chest.func_70301_a(0) == null) != allowed
                    || (cart.func_70301_a(0) != null) != allowed)
                throw new AssertionError("Hybrid hopper cart pull at " + x);
        }
    }

    private static void scan(World world, boolean cart) {
        int y = cart ? 16 : 12;
        double height = y + (cart ? 0.25 : 1.1);
        IInventory inventory;
        if (cart) {
            EntityMinecartHopper vehicle = new EntityMinecartHopper(world);
            vehicle.func_70107_b(2.5, y + 0.1, 8.5);
            inventory = vehicle;
        } else {
            world.func_147465_d(2, y, 8, Blocks.field_150438_bZ, 0, 2);
            inventory = (IInventory) world.func_147438_o(2, y, 8);
        }
        // An item centred just inside the claim overlaps the collection box.
        for (double x : new double[]{3.05, 2.6}) {
            EntityItem item = new EntityItem(world, x, height, 8.5, new ItemStack(Blocks.field_150348_b));
            if (!world.func_72838_d(item)) throw new AssertionError("Failed to spawn test drop");
            if (cart) ((EntityMinecartHopper) inventory).func_96112_aD();
            else TileEntityHopper.func_145891_a((TileEntityHopper) inventory);
            boolean allowed = x < 3;
            if (item.field_70128_L != allowed || (inventory.func_70301_a(0) != null) != allowed)
                throw new AssertionError("Hybrid world pickup at " + x + " cart=" + cart);
            if (!allowed) item.func_70106_y();
        }
    }

    private static void pickup(World world, IInventory target, int x, int y, boolean allowed) {
        EntityItem drop = new EntityItem(world, x + 0.5, y + 1.1, 8.5, new ItemStack(Blocks.field_150348_b));
        boolean moved = TileEntityHopper.func_145898_a(target, drop);
        ItemStack slot = target.func_70301_a(0);
        System.out.println("GP3D_DROP_PICKUP x=" + x + " cart=" + (target instanceof EntityMinecartHopper)
                + " moved=" + moved);
        if (moved != allowed || drop.field_70128_L != allowed || (slot != null) != allowed
                || (allowed ? slot.field_77994_a : drop.func_92059_d().field_77994_a) != 1)
            throw new AssertionError("Hybrid hopper drop pickup at " + x);
    }

    public static final class Machine extends QueuedProbe.Source {
        private MachineProbe foreign, local;

        @Override public void func_145845_h() {
            super.func_145845_h();
            if (foreign == null) return;
            World w = func_145831_w();
            // World.setBlock and World.getTileEntity, executed by the actual server tick.
            boolean protectedWrite = w.func_147449_b(3, 4, 10, Blocks.field_150340_R);
            boolean controlWrite = w.func_147449_b(1, 4, 10, Blocks.field_150340_R);
            int protectedRead = count(w.func_147438_o(3, 4, 12));
            int controlRead = count(w.func_147438_o(1, 4, 12));
            foreign.tick();
            local.tick();
            foreign = null;
            System.out.println("GP3D_MACHINE_RESULT protectedWrite=" + protectedWrite
                    + " controlWrite=" + controlWrite + " protectedRead=" + protectedRead
                    + " controlRead=" + controlRead);
        }

        private static int count(TileEntity tile) {
            if (!(tile instanceof IInventory)) return -1;
            ItemStack stack = ((IInventory) tile).func_70301_a(0);
            return stack == null ? 0 : stack.field_77994_a;
        }
    }
}

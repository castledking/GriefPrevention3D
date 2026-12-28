package com.griefprevention.fixture;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.inventory.IInventory;
import net.minecraft.network.play.client.C0EPacketClickWindow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityDispenser;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.NextTickListEntry;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Test-only mod. Never added to the GP3D artifact. Uses the real event bus and vanilla world tick. */
@Mod(modid = "gp3dtest", name = "GP3D test fixture", version = "1", acceptableRemoteVersions = "*")
public final class ForgeFixture
{
    // Keep the saved chest far outside spawn and all player view distances.
    private static final int DISTANT_X = 16384 + 8;
    private static Block machine;
    private static Block timer;
    @Mod.Instance("gp3dtest") static ForgeFixture instance;

    @Mod.EventHandler public void init(FMLPreInitializationEvent event)
    {
        machine = new BlockContainer(Material.field_151576_e)
        {
            @Override public TileEntity func_149915_a(World world, int meta) { return new Machine(); }
        }.func_149663_c("gp3d_test_machine");
        GameRegistry.registerBlock(machine, "gp3d_test_machine");
        timer = new Block(Material.field_151576_e) {}.func_149663_c("gp3d_test_timer");
        GameRegistry.registerBlock(timer, "gp3d_test_timer");
        GameRegistry.registerTileEntity(Machine.class, "gp3d_test_tile");
        MachineProbe.register();
        QueuedProbe.register();
        RandomProbe.register();
        ForgeChunkManager.setForcedChunkLoadingCallback(this, (tickets, world) -> {});
    }

    private static boolean queued(World world, int x, int y, int z)
    {
        List<?> ticks = world.func_72920_a(world.func_72938_d(x, z), false);
        return ticks != null && ticks.contains(new NextTickListEntry(x, y, z, timer));
    }

    public static final class Machine extends QueuedProbe.Source
    {
        private MachineProbe foreign, localProbe;
        private HopperProbe.Retained retained;
        private IInventory foreignChest, localChest;
        private boolean loadSavedChest;
        BuildCraftProbe fluids;
        int pipeTicks;

        @Override public void func_145845_h()
        {
            super.func_145845_h();
            if (fluids != null) fluids.tick();
            if (pipeTicks == 386) System.out.println("GP3D pipes traveling");
            if (pipeTicks > 0 && --pipeTicks == 0) System.out.println("GP3D pipe ticks complete");
            if (loadSavedChest)
            {
                loadSavedChest = false;
                World world = func_145831_w();
                // Force Forge's Anvil loader to register the saved tile while this
                // machine is active and the provider has not published the chunk.
                check(!world.func_72899_e(DISTANT_X, 4, 8), "distant chunk already loaded");
                check(world.func_147439_a(DISTANT_X, 4, 8) == Blocks.field_150486_ae, "saved chest block");
                IInventory chest = (IInventory) world.func_147438_o(DISTANT_X, 4, 8);
                check(chest != null && diamonds(chest) == 13, "saved chest contents after machine load");
                check(queued(world, DISTANT_X + 1, 4, 8), "saved timer after machine load");
                // A direct call to the loader's public queue method is still a machine action.
                world.func_147446_b(6, 8, 2, timer, 12000, 0);
                world.func_147446_b(2, 8, 0, timer, 12000, 0);
                check(queued(world, 6, 8, 2), "local timer missing");
                check(!queued(world, 2, 8, 0), "machine queued foreign timer via load path");
                System.out.println("GP3D restored saved timer and denied foreign scheduling");
                check(world.func_147438_o(2, 4, 0) == null, "machine scope lost during chunk load");
                System.out.println("GP3D machine loaded saved chest and retained claim protection");
            }
            if (foreign == null) return;
            foreign.tick();
            localProbe.tick();
            retained.tick();
            HopperProbe.insert(localChest, true);
            HopperProbe.insert(foreignChest, false);
            foreign = null;
            World w = func_145831_w();
            boolean across = w.func_147449_b(4, 4, 2, Blocks.field_150340_R);
            boolean local = w.func_147449_b(7, 4, 2, Blocks.field_150340_R);
            boolean foreignInventory = w.func_147438_o(2, 4, 0) != null;
            boolean localInventory = w.func_147438_o(7, 4, 0) != null;
            System.out.println("GP3D chunk and cached inventory passed, tile tick: " + across + " " + local + " " + foreignInventory + " " + localInventory);
        }
    }

    @Mod.EventHandler public void register(FMLServerStartingEvent e)
    {
        e.registerServerCommand(new CommandBase()
        {
            @Override public int compareTo(Object other) { return super.compareTo((ICommand) other); }
            @Override public String func_71517_b() { return "gp3dprobe"; }
            @Override public String func_71518_a(ICommandSender sender) { return "/gp3dprobe"; }
            @Override public boolean func_71519_b(ICommandSender sender) { return sender instanceof MinecraftServer; }
            @Override public void func_71515_b(ICommandSender sender, String[] args) { probe((MinecraftServer) sender, args); }
        });
    }

    static void check(boolean result, String action)
    {
        if (!result) throw new AssertionError("GP3D failed " + action);
    }

    private static boolean blocked(World w, EntityPlayerMP visitor, int x, int y, int z)
    {
        return MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(x, y, z, w, Blocks.field_150348_b, 0, visitor));
    }

    static int diamonds(IInventory inventory)
    {
        int count = 0;
        for (int slot = 0; slot < inventory.func_70302_i_(); slot++)
        {
            ItemStack stack = inventory.func_70301_a(slot);
            if (stack != null && stack.func_77973_b() == Items.field_151045_i) count += stack.field_77994_a;
        }
        return count;
    }

    private static void window(World w, EntityPlayerMP guest, int expected, boolean open)
    {
        int chest = diamonds(TileEntityHopper.func_145893_b(w, 3, 4, 3));
        int player = diamonds(guest.field_71071_by);
        boolean active = guest.field_71070_bA != guest.field_71069_bz;
        String state = "double chest=" + chest + " player=" + player + " open=" + active;
        check(player == expected && chest == 15 - expected && guest.field_71071_by.func_70445_o() == null
                && active == open, state);
        System.out.println("GP3D " + state);
    }

    private static void staff(MinecraftServer server, WorldServer w, String phase)
    {
        EntityPlayerMP staff = server.func_71203_ab().func_152612_a("ForgeStaff");
        EntityPlayerMP member = server.func_71203_ab().func_152612_a("ForgeMember");
        if ("seed".equals(phase))
        {
            w.func_147449_b(65, 4, 65, Blocks.field_150348_b);
            w.func_147449_b(66, 4, 64, Blocks.field_150486_ae);
            IInventory chest = (IInventory) w.func_147438_o(66, 4, 64);
            chest.func_70299_a(0, new ItemStack(Items.field_151045_i, 3));
            chest.func_70299_a(1, new ItemStack(Items.field_151045_i, 5));
            return;
        }
        if ("instant".equals(phase))
        {
            // Revoke and process a shift-click in the same tick, before a menu refresh can run.
            int window = staff.field_71070_bA.field_75152_c;
            check(window != 0, "open staff window");
            server.func_71203_ab().func_152610_b(staff.func_146103_bH());
            staff.field_71135_a.func_147351_a(new C0EPacketClickWindow() {
                @Override public int func_149548_c() { return window; }
                @Override public int func_149544_d() { return 1; }
                @Override public int func_149542_h() { return 1; }
                @Override public ItemStack func_149546_g() { return new ItemStack(Items.field_151045_i, 5); }
            });
            int chest = diamonds((IInventory) w.func_147438_o(66, 4, 64));
            check(chest == 5 && diamonds(staff.field_71071_by) == 3, "same-tick de-op chest=" + chest);
            return;
        }
        if ("dig".equals(phase))
        {
            check(w.func_147437_c(65, 4, 65), "staff dig allowed");
            w.func_147449_b(65, 4, 65, Blocks.field_150348_b);
            return;
        }
        check(w.func_147439_a(65, 4, 65) == Blocks.field_150348_b, "staff dig denied " + phase);
        boolean op = server.func_71203_ab().func_152596_g(staff.func_146103_bH());
        boolean allowed = "enabled".equals(phase) || "taken".equals(phase);
        check(op == !("member".equals(phase) || "revoked".equals(phase)), "operator status " + phase);
        check(blocked(w, staff, 66, 4, 64) != allowed, "staff build " + phase);
        check(blocked(w, FakePlayerFactory.get(w, staff.func_146103_bH()), 66, 4, 64), "copied staff identity");
        check(MinecraftForge.EVENT_BUS.post(new AttackEntityEvent(staff, member)), "staff PvP " + phase);
        if ("taken".equals(phase) || "revoked".equals(phase))
        {
            int chest = diamonds((IInventory) w.func_147438_o(66, 4, 64));
            check(diamonds(staff.field_71071_by) == 3 && chest == 5
                    && (staff.field_71070_bA != staff.field_71069_bz) == allowed,
                    "operator transfer " + phase + " chest=" + chest + " player=" + diamonds(staff.field_71071_by));
        }
    }

    private static void probe(MinecraftServer server, String[] args)
    {
        WorldServer w = server.func_71218_a(0);
        EntityPlayerMP owner = server.func_71203_ab().func_152612_a("ForgeOwner");
        EntityPlayerMP guest = server.func_71203_ab().func_152612_a("ForgeVisitor");
        if (args.length > 0)
        {
            switch (args[0])
            {
                case "buildcraft": BuildCraftProbe.run(w, machine, args[1]); break;
                case "pipes": BuildCraftPipes.run(w, args[1]); break;
                case "kit":
                    ItemStack[] slots = guest.field_71071_by.field_70462_a;
                    check(slots[0] != null && slots[0].func_77973_b() == Item.func_150899_d(284)
                            && slots[0].field_77994_a == 1, "missing golden shovel");
                    check(slots[1] != null && slots[1].func_77973_b() == Item.func_150899_d(280)
                            && slots[1].field_77994_a == 1, "missing stick");
                    check(slots[2] == null, "unexpected extra kit");
                    slots[0] = slots[1] = null;
                    break;
                case "ignition":
                    IgnitionProbe.verify(w, args[1], owner, guest);
                    break;
                case "splash":
                    SplashProbe.verify(w, args[1], owner, guest);
                    break;
                case "lightning":
                    LightningProbe.start(w);
                    break;
                case "randomTicks":
                    RandomProbe.start(w);
                    break;
                case "randomResult":
                case "randomPersisted":
                    RandomProbe.verify(w, "randomPersisted".equals(args[0]));
                    break;
                case "queue":
                    QueuedProbe.start(w, machine, "saved".equals(args[1]));
                    break;
                case "pending":
                case "completed":
                    QueuedProbe.verify(w, "saved".equals(args[1]), "pending".equals(args[0]));
                    break;
                case "staff":
                    staff(server, w, args[1]);
                    break;
                case "terrain":
                    w.func_147449_b(-4, 4, -4, Blocks.field_150348_b);
                    w.func_147465_d(4, 3, -4, Blocks.field_150355_j, 0, 2);
                    w.func_147465_d(-3, 4, 4, Blocks.field_150329_H, 1, 2);
                    owner.field_71071_by.func_70299_a(owner.field_71071_by.field_70461_c, new ItemStack(Items.field_151055_y));
                    break;
                case "outline":
                    for (int x = -4; x <= 4; ++x)
                        for (int z = -4; z <= 4; ++z)
                        {
                            if (Math.max(Math.abs(x), Math.abs(z)) != 4) continue;
                            if (x == -4 && z == -4)
                                check(w.func_147439_a(x, 4, z) == Blocks.field_150348_b, "preview stone");
                            else
                                check(w.func_147439_a(x, 3, z) == (x == 4 && z == -4
                                        ? Blocks.field_150355_j : Blocks.field_150349_c), "preview floor");
                        }
                    check(w.func_147439_a(-3, 4, 4) == Blocks.field_150329_H, "preview plant");
                    break;
                case "platform": w.func_147449_b(23, 5, 7, Blocks.field_150348_b); break;
                case "seedDistantChest":
                    w.func_147449_b(DISTANT_X + 1, 4, 8, timer);
                    w.func_147446_b(DISTANT_X + 1, 4, 8, timer, 12000, 0);
                    w.func_147449_b(DISTANT_X, 4, 8, Blocks.field_150486_ae);
                    ((IInventory) w.func_147438_o(DISTANT_X, 4, 8)).func_70299_a(0, new ItemStack(Items.field_151045_i, 13));
                    break;
                case "loadDistantChest":
                    w.func_147449_b(6, 8, 2, timer);
                    w.func_147449_b(2, 8, 0, timer);
                    ((Machine) w.func_147438_o(6, 4, 2)).loadSavedChest = true;
                    break;
                case "rails":
                case "reloadRails":
                    check(!blocked(w, owner, 21, 5, 5) && blocked(w, owner, 21, 6, 5), "rail floor");
                    check(blocked(w, owner, 22, 6, 9) && blocked(w, owner, 22, 7, 9), "rail in claim");
                    check(!blocked(w, owner, 16, 5, 9) && !blocked(w, owner, 16, 6, 9), "rail wilderness");
                    if (args[0].equals("rails")) RailProbe.start(w, false);
                    else RailProbe.persisted(w, false);
                    break;
                case "persisted":
                    // Read back independently, outside the actor scope, on both sides of restart.
                    check(w.func_147438_o(2, 4, 0) instanceof IInventory && w.func_147437_c(2, 5, 0), "chest unobstructed");
                    HopperProbe.persisted(w);
                    MachineProbe.verifyDelayed(w, -6, -3);
                    for (int x : new int[]{-4, -6})
                    {
                        IInventory inventory = (IInventory) w.func_147438_o(x, 6, -3);
                        check((inventory.func_70301_a(0) != null) == (x == -4), "cached extraction " + x);
                        check(inventory.func_70301_a(1) == null, "cached insertion " + x);
                        check(w.func_147439_a(x, 8, -3) == (x == -4 ? Blocks.field_150348_b : Blocks.field_150340_R),
                                "chunk write " + x);
                    }
                    break;
                case "released":
                    HopperProbe.released(w);
                    break;
                case "window":
                    for (int x : new int[]{3, 4}) w.func_147449_b(x, 4, 3, Blocks.field_150486_ae);
                    IInventory combined = TileEntityHopper.func_145893_b(w, 3, 4, 3);
                    check(combined.func_70302_i_() == 54, "double chest size");
                    // The right half remains in wilderness when only x=3 is claimed.
                    for (int i = 0; i < 3; i++) combined.func_70299_a(27 + i, new ItemStack(Items.field_151045_i, 3 + 2 * i));
                    check(diamonds((IInventory) w.func_147438_o(4, 4, 3)) == 15, "right chest seeded");
                    break;
                case "trusted": window(w, guest, 3, true); break;
                case "revoked": window(w, guest, 3, false); break;
                case "wilderness": window(w, guest, 8, true); break;
                case "split": window(w, guest, 8, false); break;
                case "pvp":
                    check(!MinecraftForge.EVENT_BUS.post(new AttackEntityEvent(guest, owner)), "enabled PvP");
                    break;
                case "3d":
                    IgnitionProbe.verify(w, args[0], owner, guest);
                    check(blocked(w, guest, 2, 4, 2) && blocked(w, guest, 2, 6, 2)
                            && !blocked(w, guest, 2, 3, 2) && !blocked(w, guest, 2, 7, 2), "3D limits");
                    HopperProbe.floor(w);
                    break;
                case "shape":
                    IgnitionProbe.verify(w, args[0], owner, guest);
                    check(blocked(w, guest, 41, 4, 45) && blocked(w, guest, 45, 4, 41)
                            && !blocked(w, guest, 45, 4, 45), "concave notch");
                    break;
                default: throw new AssertionError("Unknown probe");
            }
            System.out.println("GP3D probe passed " + String.join(" ", args));
            return;
        }
        check(MinecraftForge.EVENT_BUS.post(new AttackEntityEvent(guest, owner)), "disabled PvP");
        check(MinecraftForge.EVENT_BUS.post(new EntityInteractEvent(guest, new EntityBoat(w, 2, 4, 1))), "boat");
        check(!MinecraftForge.EVENT_BUS.post(new EntityInteractEvent(guest, new EntityBoat(w, 6, 4, 1))), "wild boat");
        FakePlayer fake = FakePlayerFactory.get(w, owner.func_146103_bH());
        w.func_147449_b(2, 4, 0, Blocks.field_150486_ae);
        w.func_147449_b(7, 4, 0, Blocks.field_150486_ae);
        w.func_147449_b(2, 4, 2, machine);
        w.func_147449_b(6, 4, 2, machine);
        check(MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(2, 4, 2, w, machine, 0, fake)), "fake break");
        check(!MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(2, 4, 2, w, machine, 0, owner)), "owner break");
        check(MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent(fake, PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK,
                2, 4, 2, 1, w)), "fake machine use");
        check(MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent(guest, PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK,
                2, 4, 2, 1, w)), "guest machine use");
        check(MinecraftForge.EVENT_BUS.post(new BlockEvent.MultiPlaceEvent(Arrays.asList(
                BlockSnapshot.getBlockSnapshot(w, 6, 4, 2), BlockSnapshot.getBlockSnapshot(w, 4, 4, 2)), machine, guest)),
                "multi-place across claim");
        check(!MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent(guest, PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK,
                6, 4, 2, 1, w)), "wilderness machine use");
        // Trigger the actual liquid update at the boundary and a wilderness control.
        for (int x : new int[]{5, 11})
        {
            w.func_147465_d(x, 4, -2, Blocks.field_150358_i, 0, 2);
            Blocks.field_150358_i.func_149674_a(w, x, 4, -2, new Random(1));
        }
        check(w.func_147437_c(4, 4, -2) && !w.func_147437_c(10, 4, -2), "water");
        w.func_147449_b(4, 9, 0, Blocks.field_150344_f);
        w.func_147449_b(5, 9, 0, Blocks.field_150344_f);
        w.func_72876_a(null, 5.0, 9.5, 0.5, 4.0f, true);
        check(w.func_147439_a(4, 9, 0) == Blocks.field_150344_f && w.func_147437_c(5, 9, 0), "explosion");
        for (int x : new int[]{5, 12})
        {
            w.func_147449_b(x, 34, 0, Blocks.field_150367_z);
            w.func_72921_c(x, 34, 0, 4, 2);
            TileEntityDispenser dispenser = (TileEntityDispenser) w.func_147438_o(x, 34, 0);
            dispenser.func_70299_a(0, new ItemStack(Items.field_151131_as));
            Blocks.field_150367_z.func_149674_a(w, x, 34, 0, new Random(1));
            check(w.func_147437_c(x - 1, 34, 0) == (x == 5), "water bucket dispenser " + x);
            w.func_147465_d(x - 1, 15, 0, Blocks.field_150348_b, 0, 2);
            w.func_147465_d(x + 1, 15, 0, Blocks.field_150451_bX, 0, 2);
            w.func_147465_d(x, 15, 0, Blocks.field_150331_J, 4, 2);
            boolean pushed = Blocks.field_150331_J.func_149696_a(w, x, 15, 0, 0, 4);
            check(pushed == (x == 12), "powered piston " + x);
            w.func_147449_b(x, 21, 0, Blocks.field_150424_aL);
            w.func_147449_b(x - 1, 22, 0, Blocks.field_150344_f);
            w.func_147449_b(x, 22, 0, Blocks.field_150480_ab);
            // Force a successful random ignition roll in both cases.
            Blocks.field_150480_ab.func_149674_a(w, x, 22, 0, new Random() {
                @Override public int nextInt(int bound) { return 0; }
            });
            check((w.func_147439_a(x - 1, 22, 0) == Blocks.field_150344_f) == (x == 5), "burn " + x);
        }
        HopperProbe.boundary(w);
        // Negative world coordinates ensure both local chunk offsets are converted correctly.
        for (int x : new int[]{-4, -6})
        {
            w.func_147449_b(x, 6, -3, Blocks.field_150486_ae);
            ((IInventory) w.func_147438_o(x, 6, -3)).func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        }
        Machine source = (Machine) w.func_147438_o(6, 4, 2);
        source.foreignChest = (IInventory) w.func_147438_o(2, 4, 0);
        source.localChest = (IInventory) w.func_147438_o(7, 4, 0);
        source.retained = new HopperProbe.Retained(w);
        source.foreign = new MachineProbe(w, -4, 6, -3, false);
        source.localProbe = new MachineProbe(w, -6, 6, -3, true);
        System.out.println("GP3D event and world probes passed");
    }
}

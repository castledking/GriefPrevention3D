package com.griefprevention.fixture;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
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
        if (!world.func_147449_b(2, 4, 10, machine)) throw new AssertionError("Machine placement failed");
        Machine source = (Machine) world.func_147438_o(2, 4, 10);
        source.foreign = new MachineProbe(world, 3, 4, 12);
        source.local = new MachineProbe(world, 1, 4, 12);
    }

    public static final class Machine extends TileEntity {
        private MachineProbe foreign, local;

        @Override public void func_145845_h() {
            if (foreign == null) return;
            World w = func_145831_w();
            // World.setBlock and World.getTileEntity, executed by the actual server tick.
            boolean protectedWrite = w.func_147449_b(3, 4, 10, Blocks.field_150340_R);
            boolean controlWrite = w.func_147449_b(1, 4, 10, Blocks.field_150340_R);
            int protectedRead = count(w.func_147438_o(3, 4, 12));
            int controlRead = count(w.func_147438_o(1, 4, 12));
            foreign.tick(false);
            local.tick(true);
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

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
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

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
        if (!world.func_147449_b(2, 4, 10, machine)) throw new AssertionError("Machine placement failed");
    }

    public static final class Machine extends TileEntity {
        private boolean ran;

        @Override public void func_145845_h() {
            if (ran) return;
            ran = true;
            World w = func_145831_w();
            // World.setBlock and World.getTileEntity, executed by the actual server tick.
            boolean protectedWrite = w.func_147449_b(3, 4, 10, Blocks.field_150340_R);
            boolean controlWrite = w.func_147449_b(1, 4, 10, Blocks.field_150340_R);
            int protectedRead = count(w.func_147438_o(3, 4, 12));
            int controlRead = count(w.func_147438_o(1, 4, 12));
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

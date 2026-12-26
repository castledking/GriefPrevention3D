package com.griefprevention.fixture;

import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.item.EntityMinecartChest;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import java.util.Random;

/** Acquired outside the tile tick. Both native Forge and hybrid probes exercise the same paths. */
final class MachineProbe
{
    private static Block delayed;
    private static final int LEVEL = 43;
    private final int x, y, z;
    private final boolean allowed;
    private final IInventory cached;
    private final Chunk chunk;
    private final AlternateChest alternate, near;
    private final InventoryLargeChest combined, reversed;
    private final EntityMinecartChest cart;

    static void register()
    {
        delayed = new Block(Material.field_151576_e)
        {
            @Override public void func_149674_a(World world, int x, int y, int z, Random random)
            {
                // A machine may enqueue an update on its own side, never on the
                // protected block. That callback must still respect the boundary.
                if (world.func_72805_g(x, y, z) == 1)
                {
                    world.func_147449_b(x, y + 3, z, Blocks.field_150340_R);
                    System.out.println("GP3D delayed marker at " + x);
                    return;
                }
                for (int tx : new int[]{x, x + 2})
                {
                    boolean write = world.func_147449_b(tx, y + 1, z, Blocks.field_150340_R);
                    IInventory chest = (IInventory) world.func_147438_o(tx, y + 2, z);
                    boolean take = chest != null && chest.func_70298_a(0, 1) != null;
                    System.out.println("GP3D deferred target local=" + (tx == x) + " write=" + write + " take=" + take);
                    if (write != (tx == x) || take != (tx == x))
                        throw new AssertionError("Deferred write/extraction " + write + "/" + take + " at " + tx);
                }
                System.out.println("GP3D deferred block and chest checks passed");
            }
        }.func_149663_c("gp3d_deferred");
        GameRegistry.registerBlock(delayed, "gp3d_deferred");
    }

    static void verifyDelayed(World world, int x, int z)
    {
        // Identical marker blocks. The machine could enqueue only the wilderness
        // marker. The console enqueued the third one from outside any machine tick.
        if (world.func_147439_a(x - 2, LEVEL + 3, z) != Blocks.field_150340_R
                || !world.func_147437_c(x + 2, LEVEL + 3, z)
                || world.func_147439_a(x + 4, LEVEL + 3, z) != Blocks.field_150340_R)
            throw new AssertionError("Deferred queue boundaries at " + x);
        for (int tx : new int[]{x, x + 2})
        {
            // Called from the console before and after restart, outside both tick scopes.
            IInventory chest = (IInventory) world.func_147438_o(tx, LEVEL + 2, z);
            ItemStack stack = chest.func_70301_a(0);
            if (world.func_147439_a(tx, LEVEL + 1, z) != (tx == x ? Blocks.field_150340_R : Blocks.field_150348_b)
                    || (tx == x ? stack != null : stack == null || stack.field_77994_a != 1))
                throw new AssertionError("Deferred block or inventory contents at " + tx);
        }
    }

    MachineProbe(World level, int x, int y, int z, boolean allowed)
    {
        this.x = x & 15;
        this.y = y;
        this.z = z & 15;
        this.allowed = allowed;
        chunk = level.func_72938_d(x, z);
        cached = (IInventory) level.func_147438_o(x, y, z);
        if (cached.func_70301_a(0) == null || cached.func_70301_a(1) != null)
            throw new AssertionError("Missing inventory control at " + x + "," + z);
        // Both fixtures place the protected test chest two blocks east of the control.
        // Reuse a wrapper even when only its far end is now protected.
        near = new AlternateChest(level, x - 2, y, z);
        alternate = new AlternateChest(level, x, y, z);
        combined = new InventoryLargeChest("fixture", near, cached);
        reversed = new InventoryLargeChest("fixture", cached, near);
        cart = new EntityMinecartChest(level, x + 0.5, y, z + 0.5);
        cart.func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        cart.func_70299_a(2, new ItemStack(Blocks.field_150348_b));
        level.func_147465_d(x, y + 2, z, Blocks.field_150348_b, 0, 2);
        level.func_147465_d(x, LEVEL + 1, z, Blocks.field_150348_b, 0, 2);
        level.func_147465_d(x, LEVEL + 2, z, Blocks.field_150486_ae, 0, 2);
        ((IInventory) level.func_147438_o(x, LEVEL + 2, z)).func_70299_a(0, new ItemStack(Blocks.field_150348_b));
        level.func_147465_d(x, LEVEL, z, delayed, allowed ? 0 : 1, 2);
        if (allowed)
        {
            level.func_147465_d(x - 2, LEVEL, z, delayed, 1, 2);
            level.func_147465_d(x + 4, LEVEL, z, delayed, 1, 2);
            level.func_147464_a(x + 4, LEVEL, z, delayed, 2);
        }
    }

    /** Query the real block, metadata and slots, including a mutation through a pre-existing handle. */
    void tick()
    {
        int worldX = (chunk.field_76635_g << 4) + x, worldZ = (chunk.field_76647_h << 4) + z;
        chunk.field_76637_e.func_147464_a(worldX, LEVEL, worldZ, delayed, allowed ? 4 : 2);
        if (allowed) chunk.field_76637_e.func_147464_a(worldX - 2, LEVEL, worldZ, delayed, 2);
        // Select the unclaimed half in both orientations. A protected partner must
        // prevent the entire transaction, even if the requested slot is local.
        boolean reverseRead = reversed.func_70301_a(cached.func_70302_i_()) != null;
        boolean wrapped = slots(combined, allowed) && reverseRead == allowed;
        boolean custom = slots(alternate, allowed);
        boolean cartSlots = slots(cart, allowed);
        if (!wrapped || !custom || !cartSlots || !near.hasExpectedContents(allowed) || !alternate.hasExpectedContents(allowed))
            throw new AssertionError("Machine inventory expected allowed=" + allowed
                    + ", checks passed for wrapper/custom/cart=" + wrapped + "/" + custom + "/" + cartSlots);
        System.out.println("GP3D cached wrapper, overridden inventory and cart checks passed, allowed=" + allowed);
        boolean write = chunk.func_150807_a(x, y + 2, z, Blocks.field_150340_R, 0);
        boolean meta = chunk.func_76589_b(x, y + 2, z, 1);
        boolean lookup = chunk.func_150806_e(x, y, z) != null;
        boolean read = cached.func_70301_a(0) != null;
        boolean extract = cached.func_70298_a(0, 1) != null;
        cached.func_70299_a(1, new ItemStack(Blocks.field_150340_R));
        boolean insert = cached.func_70304_b(1) != null;
        if (write != allowed || meta != allowed || lookup != allowed || read != allowed
                || extract != allowed || insert != allowed
                || chunk.func_150810_a(x, y + 2, z) != (allowed ? Blocks.field_150340_R : Blocks.field_150348_b)
                || chunk.func_76628_c(x, y + 2, z) != (allowed ? 1 : 0))
            throw new AssertionError("Machine expected " + allowed + ", chunk write/metadata/lookup "
                    + write + "/" + meta + "/" + lookup + ", cached read/extract/insert "
                    + read + "/" + extract + "/" + insert);
    }

    private static boolean slots(IInventory inventory, boolean allowed)
    {
        boolean read = inventory.func_70301_a(0) != null;
        boolean extract = inventory.func_70298_a(0, 1) != null;
        inventory.func_70299_a(1, new ItemStack(Blocks.field_150340_R));
        // Start closing-slot removal with an occupied slot, independent of the setter.
        boolean remove = inventory.func_70304_b(2) != null;
        ItemStack input = new ItemStack(Blocks.field_150340_R);
        ItemStack remaining = TileEntityHopper.func_145889_a(inventory, input, -1);
        return read == allowed && extract == allowed && remove == allowed
                && (allowed ? remaining == null && inventory.func_70301_a(0) == input
                            : remaining == input && input.field_77994_a == 1);
    }

    // A mod overriding vanilla inventory methods can use completely separate backing storage.
    private static final class AlternateChest extends TileEntityChest
    {
        private final ItemStack initial = new ItemStack(Blocks.field_150348_b);
        private final ItemStack closing = new ItemStack(Blocks.field_150348_b);
        private final ItemStack[] contents = {initial, null, closing};

        AlternateChest(World level, int x, int y, int z)
        {
            func_145834_a(level);
            field_145851_c = x;
            field_145848_d = y;
            field_145849_e = z;
        }

        boolean hasExpectedContents(boolean allowed)
        {
            if (allowed) return contents[0] != null && contents[0] != initial
                    && contents[1] != null && contents[2] == null;
            return contents[0] == initial && contents[1] == null && contents[2] == closing;
        }

        @Override public int func_70302_i_() { return contents.length; }
        @Override public ItemStack func_70301_a(int slot) { return contents[slot]; }
        @Override public void func_70299_a(int slot, ItemStack stack) { contents[slot] = stack; }
        @Override public ItemStack func_70298_a(int slot, int amount) { return take(slot); }
        @Override public ItemStack func_70304_b(int slot) { return take(slot); }

        private ItemStack take(int slot)
        {
            ItemStack stack = contents[slot];
            contents[slot] = null;
            return stack;
        }
    }
}

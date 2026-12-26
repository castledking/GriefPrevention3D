package com.griefprevention.forge.runtime;

import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.entity.Entity;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import java.lang.reflect.Field;

/** Track the actual tile for one server tick. The installed platform supplies the claim lookup. */
public final class MachineHooks
{
    @FunctionalInterface
    public interface Policy
    {
        boolean allows(TileEntity tile, World world, int x, int y, int z);
    }

    private static final ThreadLocal<TileEntity> MACHINE = new ThreadLocal<>();
    static volatile Policy policy;

    private MachineHooks() {}

    public static void tick(TileEntity tile)
    {
        TileEntity previous = MACHINE.get();
        MACHINE.set(tile);
        try
        {
            tile.func_145845_h();
        }
        finally
        {
            if (previous == null) MACHINE.remove();
            else MACHINE.set(previous);
        }
    }

    public static boolean chunk(Chunk target, int x, int y, int z)
    {
        // Chunk APIs take local X/Z and absolute Y, including in negative chunks.
        return machine(target.field_76637_e, (target.field_76635_g << 4) + x, y, (target.field_76647_h << 4) + z);
    }

    public static boolean inventory(Object target)
    {
        // The transformer matches declarations without loading mod classes. Require an actual
        // IInventory at runtime and re-check its current location on every access.
        if (MACHINE.get() == null || !(target instanceof IInventory)) return true;
        if (target instanceof TileEntity)
        {
            TileEntity tile = (TileEntity) target;
            World world = tile.func_145831_w();
            return world != null && machine(world, tile.field_145851_c, tile.field_145848_d, tile.field_145849_e);
        }
        if (target instanceof Entity)
        {
            Entity entity = (Entity) target;
            return entity.field_70170_p != null && machine(entity.field_70170_p, (int) Math.floor(entity.field_70165_t),
                    (int) Math.floor(entity.field_70163_u), (int) Math.floor(entity.field_70161_v));
        }
        return !(target instanceof InventoryLargeChest) || CombinedChest.allowed((InventoryLargeChest) target);
    }

    // Resolve the two SRG fields once, lazily. A cached wrapper may no longer describe
    // neighboring blocks, so checking the current block at a single coordinate is insufficient.
    private static final class CombinedChest
    {
        private static final Field FIRST = ReflectionHelper.findField(InventoryLargeChest.class, "field_70477_b");
        private static final Field SECOND = ReflectionHelper.findField(InventoryLargeChest.class, "field_70478_c");

        private static boolean allowed(InventoryLargeChest chest)
        {
            try
            {
                return inventory(FIRST.get(chest)) && inventory(SECOND.get(chest));
            }
            catch (IllegalAccessException failure)
            {
                throw new IllegalStateException("Cannot check combined chest inventories", failure);
            }
        }
    }

    public static boolean machine(World world, int x, int y, int z)
    {
        TileEntity tile = MACHINE.get();
        if (tile == null || world.field_72995_K) return true;
        Policy active = policy;
        return active != null && active.allows(tile, world, x, y, z);
    }
}

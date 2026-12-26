package com.griefprevention.forge.runtime;

import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import java.lang.reflect.Field;
import java.util.Random;
import java.util.function.Predicate;

/** Scope a tile or scheduled block update to its source. The platform supplies the claim lookup. */
public final class MachineHooks
{
    @FunctionalInterface
    public interface Policy
    {
        boolean allows(Origin source, World world, int x, int y, int z);
    }

    private static final ThreadLocal<Origin> MACHINE = new ThreadLocal<>();
    static volatile Policy policy;

    private MachineHooks() {}

    static final class Origin implements AutoCloseable
    {
        final World world;
        final int x, y, z;
        private final Origin previous;

        private Origin(World world, int x, int y, int z)
        {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            previous = MACHINE.get();
            MACHINE.set(this);
        }

        @Override public void close()
        {
            if (previous == null) MACHINE.remove();
            else MACHINE.set(previous);
        }
    }

    public static void tick(TileEntity tile)
    {
        try (Origin ignored = new Origin(tile.func_145831_w(), tile.field_145851_c, tile.field_145848_d, tile.field_145849_e))
        {
            tile.func_145845_h();
        }
    }

    private static boolean vanilla(Block block)
    {
        return block.getClass().getName().startsWith("net.minecraft.");
    }

    public static boolean schedule(World world, int x, int y, int z, Block block)
    {
        // A remote machine must not start a protected custom block as a new local actor.
        return MACHINE.get() == null || vanilla(block) || machine(world, x, y, z);
    }

    public static void scheduled(Block block, World world, int x, int y, int z, Random random)
    {
        // Vanilla physics has separate policies. A mod's scheduled block update may
        // run many ticks after its initiating tile, and may have no tile of its own.
        if (vanilla(block))
        {
            block.func_149674_a(world, x, y, z, random);
            return;
        }
        try (Origin ignored = new Origin(world, x, y, z))
        {
            block.func_149674_a(world, x, y, z, random);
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
        return !(target instanceof InventoryLargeChest)
                || CombinedChest.allowed((InventoryLargeChest) target, MachineHooks::inventory);
    }

    // Resolve the two SRG fields once, lazily. A cached wrapper may no longer describe
    // neighboring blocks, so checking the current block at a single coordinate is insufficient.
    static final class CombinedChest
    {
        private static final Field FIRST = ReflectionHelper.findField(InventoryLargeChest.class, "field_70477_b");
        private static final Field SECOND = ReflectionHelper.findField(InventoryLargeChest.class, "field_70478_c");

        static boolean allowed(InventoryLargeChest chest, Predicate<Object> access)
        {
            try
            {
                return access.test(FIRST.get(chest)) && access.test(SECOND.get(chest));
            }
            catch (IllegalAccessException failure)
            {
                throw new IllegalStateException("Cannot check combined chest inventories", failure);
            }
        }
    }

    public static boolean machine(World world, int x, int y, int z)
    {
        Origin source = MACHINE.get();
        if (source == null || world.field_72995_K) return true;
        Policy active = policy;
        return active != null && active.allows(source, world, x, y, z);
    }
}

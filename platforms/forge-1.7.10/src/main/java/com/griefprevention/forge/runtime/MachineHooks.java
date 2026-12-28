package com.griefprevention.forge.runtime;

import com.google.common.collect.MapMaker;
import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityMinecartChest;
import net.minecraft.entity.item.EntityMinecartContainer;
import net.minecraft.entity.item.EntityMinecartHopper;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraft.tileentity.TileEntityBrewingStand;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityDispenser;
import net.minecraft.tileentity.TileEntityDropper;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.tileentity.TileEntityHopper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.IFluidHandler;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/** Scope a tile or block update to its source. The platform supplies the claim lookup. */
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
        private TileEntity machine;
        private Chunk restoringChunk;
        private TileEntity restoringTile;
        private SavedTick restoringTick;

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
        try (Origin origin = new Origin(tile.func_145831_w(), tile.field_145851_c, tile.field_145848_d, tile.field_145849_e))
        {
            if (!tile.getClass().getName().startsWith("net.minecraft."))
            {
                origin.machine = tile;
                InventoryReferences.revalidate(tile);
            }
            tile.func_145845_h();
        }
    }

    public static void shared(ItemStack item, IInventory target)
    {
        Origin origin = MACHINE.get();
        if (item == null || origin == null || origin.machine == null) return;
        InventoryReferences.remember(origin.machine, target, item);
    }

    // Vanilla exposes live ItemStacks. A mod may legitimately edit one without another slot call.
    // Recheck before that same tile runs again, detaching only stacks still in a now-inaccessible
    // inventory. Weak keys keep this bookkeeping from retaining unloaded tiles, worlds or stacks.
    private static final class InventoryReferences
    {
        private static final Map<Class<?>, Field> CONTENTS = new HashMap<>();
        private static final Map<TileEntity, Map<IInventory, Set<ItemStack>>> shared =
                new MapMaker().weakKeys().makeMap();

        static
        {
            // Only these exact vanilla classes have known storage. Mods may override
            // accessors and store the same slot somewhere completely different.
            CONTENTS.put(TileEntityChest.class, ReflectionHelper.findField(TileEntityChest.class, "field_145985_p"));
            CONTENTS.put(TileEntityHopper.class, ReflectionHelper.findField(TileEntityHopper.class, "field_145900_a"));
            CONTENTS.put(TileEntityFurnace.class, ReflectionHelper.findField(TileEntityFurnace.class, "field_145957_n"));
            CONTENTS.put(TileEntityBrewingStand.class, ReflectionHelper.findField(TileEntityBrewingStand.class, "field_145945_j"));
            CONTENTS.put(TileEntityBeacon.class, ReflectionHelper.findField(TileEntityBeacon.class, "field_146011_o"));
            Field dispenser = ReflectionHelper.findField(TileEntityDispenser.class, "field_146022_i");
            CONTENTS.put(TileEntityDispenser.class, dispenser);
            CONTENTS.put(TileEntityDropper.class, dispenser);
            Field cart = ReflectionHelper.findField(EntityMinecartContainer.class, "field_94113_a");
            CONTENTS.put(EntityMinecartChest.class, cart);
            CONTENTS.put(EntityMinecartHopper.class, cart);
        }

        static void remember(TileEntity machine, IInventory target, ItemStack item)
        {
            if (!CONTENTS.containsKey(target.getClass())) return;
            shared.computeIfAbsent(machine, key -> new WeakHashMap<>())
                    .computeIfAbsent(target, key -> Collections.newSetFromMap(new WeakHashMap<>()))
                    .add(item);
        }

        private static boolean accessible(IInventory target)
        {
            // Never load a chunk just to recheck an old reference. For a moving
            // cart the current position matters, not where the stack was obtained.
            if (target instanceof TileEntity)
            {
                TileEntity tile = (TileEntity) target;
                World world = tile.func_145831_w();
                return !tile.func_145837_r() && world != null
                        && world.func_72899_e(tile.field_145851_c, tile.field_145848_d, tile.field_145849_e)
                        && inventory(tile);
            }
            Entity cart = (Entity) target;
            return !cart.field_70128_L && cart.field_70170_p != null
                    && cart.field_70170_p.func_72899_e((int) Math.floor(cart.field_70165_t),
                            (int) Math.floor(cart.field_70163_u), (int) Math.floor(cart.field_70161_v))
                    && inventory(cart);
        }

        static void revalidate(TileEntity machine)
        {
            Map<IInventory, Set<ItemStack>> targets = shared.get(machine);
            if (targets == null) return;
            targets.entrySet().removeIf(entry -> {
                IInventory target = entry.getKey();
                Set<ItemStack> items = entry.getValue();
                if (items.isEmpty()) return true;
                if (accessible(target)) return false;
                try
                {
                    // Replace in place without notifying neighbors, clamping counts or
                    // calling a guarded setter under the machine's revoked permissions.
                    Field field = CONTENTS.get(target.getClass());
                    Object storage = field.get(target);
                    if (target instanceof TileEntityBeacon)
                    {
                        // The beacon has a single payment stack instead of an array.
                        if (storage != null && items.contains(storage)) field.set(target, ((ItemStack) storage).func_77946_l());
                        return true;
                    }
                    ItemStack[] contents = (ItemStack[]) storage;
                    for (int i = 0; i < contents.length; i++)
                    {
                        ItemStack item = contents[i];
                        if (item != null && items.contains(item)) contents[i] = item.func_77946_l();
                    }
                }
                catch (IllegalAccessException failure)
                {
                    throw new IllegalStateException("Cannot detach retained inventory items", failure);
                }
                return true;
            });
            if (targets.isEmpty()) shared.remove(machine);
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

    private static final class SavedTick
    {
        final World world;
        final int x, y, z;
        final Block block;

        SavedTick(World world, int x, int y, int z, Block block)
        {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.block = block;
        }
    }

    // Forge loads the queue before publishing this chunk. A normal policy check
    // here could both discard legitimate ticks and load the same chunk again.
    public static void restoreTick(World world, int x, int y, int z, Block block, int delay, int priority)
    {
        Origin source = MACHINE.get();
        if (source == null)
        {
            world.func_147446_b(x, y, z, block, delay, priority);
            return;
        }
        SavedTick previous = source.restoringTick;
        source.restoringTick = new SavedTick(world, x, y, z, block);
        try
        {
            world.func_147446_b(x, y, z, block, delay, priority);
        }
        finally
        {
            source.restoringTick = previous;
        }
    }

    public static boolean loadTick(World world, int x, int y, int z, Block block)
    {
        Origin source = MACHINE.get();
        if (source == null) return true;
        SavedTick tick = source.restoringTick;
        if (tick != null && tick.world == world && tick.x == x && tick.y == y && tick.z == z && tick.block == block)
        {
            source.restoringTick = null;
            return true;
        }
        return schedule(world, x, y, z, block);
    }

    public static void scheduled(Block block, World world, int x, int y, int z, Random random)
    {
        // Both scheduled and random ticks can run without a tile. Give a custom
        // block its own origin while leaving vanilla physics to its usual policies.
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

    // A machine (even a ticking vanilla chest) can synchronously load another chunk.
    // Restoring that chunk's saved tiles is not a write by the machine. Looking up
    // their blocks through the world here would start the same load all over again.
    public static void restoreTile(Chunk target, TileEntity tile)
    {
        Origin source = MACHINE.get();
        if (source == null)
        {
            target.func_150813_a(tile);
            return;
        }
        source.restoringChunk = target;
        source.restoringTile = tile;
        try
        {
            target.func_150813_a(tile);
        }
        finally
        {
            source.restoringChunk = null;
            source.restoringTile = null;
        }
    }

    public static boolean setTile(Chunk target, int x, int y, int z, TileEntity tile)
    {
        Origin source = MACHINE.get();
        if (source == null) return true;
        if (source.restoringChunk == target && source.restoringTile == tile)
        {
            // Consume the exact registration before any callbacks, leaving other
            // chunk writes and inventory accesses under the original policy.
            source.restoringChunk = null;
            source.restoringTile = null;
            return true;
        }
        return chunk(target, x, y, z);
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
        return located(target);
    }

    // A machine can retain an IFluidHandler, skipping the guarded world lookup on later ticks.
    // Simulations and commits must agree so the sender never consumes a rejected transfer.
    public static boolean fluid(Object target)
    {
        return MACHINE.get() == null || !(target instanceof IFluidHandler) || located(target);
    }

    public static TileEntity pipeNeighbor(TileEntity neighbor, TileEntity pipe)
    {
        if (neighbor == null || MACHINE.get() == null) return neighbor;
        return neighbor.func_145831_w() == pipe.func_145831_w() && link(pipe,
                neighbor.field_145851_c, neighbor.field_145848_d, neighbor.field_145849_e) ? neighbor : null;
    }

    public static boolean pipeOutput(ForgeDirection direction, boolean open)
    {
        Origin current = MACHINE.get();
        return open && (current == null || machine(current.world, current.x + direction.offsetX,
                current.y + direction.offsetY, current.z + direction.offsetZ));
    }

    public static int pipeBlockedFaces(int faces, ForgeDirection side)
    {
        int bit = 1 << side.ordinal();
        return pipeOutput(side, true) ? faces & ~bit : faces | bit;
    }

    public static boolean pipeReopened(int faces)
    {
        if (faces == 0) return false;
        Origin current = MACHINE.get();
        // Recheck only faces BuildCraft refreshed during a denial. Stagger
        // the lookups so a long pipe run doesn't refresh in the same tick.
        if (current == null || ((current.world.func_82737_E() + current.x + current.y + current.z) & 15) != 0)
            return false;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS)
            if ((faces & (1 << side.ordinal())) != 0 && pipeOutput(side, true)) return true;
        return false;
    }

    public static boolean pipeHandoff(ForgeDirection output, ForgeDirection input, Set<ForgeDirection> visited)
    {
        if (pipeOutput(output, true)) return true;
        // The original route excluded the incoming side. Let reverseItem consider
        // it again under the normal pipe, inventory and current claim checks.
        if (input != null) visited.remove(input.getOpposite());
        return false;
    }

    public static ForgeDirection pipeReturn(ForgeDirection route, ForgeDirection previous)
    {
        // A full or removed source can leave a reversed traveler without a
        // destination. UNKNOWN ejects the stack. Retry the blocked handoff
        // instead, letting the normal boundary and routing checks run again.
        if (route == ForgeDirection.UNKNOWN && previous != null && previous != ForgeDirection.UNKNOWN
                && !pipeOutput(previous, true)) return previous;
        return route;
    }

    public static boolean bounce(boolean enabled, TileEntity pipe, ForgeDirection direction)
    {
        return enabled || (direction != null && direction != ForgeDirection.UNKNOWN && !link(pipe,
                pipe.field_145851_c + direction.offsetX, pipe.field_145848_d + direction.offsetY, pipe.field_145849_e + direction.offsetZ));
    }

    // BuildCraft 7.1 traverses cached vertical links even outside tile ticks, e.g. a bucket
    // used on the top tank can drain the bottom tank. Stop traversal at each claim boundary.
    public static boolean tankLink(TileEntity source, int step)
    {
        return link(source, source.field_145851_c, source.field_145848_d + step, source.field_145849_e);
    }

    private static boolean link(TileEntity source, int x, int y, int z)
    {
        World world = source.func_145831_w();
        if (world == null || source.func_145837_r()) return false;
        if (world.field_72995_K) return true;
        if (!world.func_72899_e(x, y, z)) return false;
        Origin current = MACHINE.get();
        if (current != null && current.machine == source) return machine(world, x, y, z);
        try (Origin ignored = new Origin(world, source.field_145851_c, source.field_145848_d, source.field_145849_e))
        {
            return machine(world, x, y, z);
        }
    }

    private static boolean located(Object target)
    {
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

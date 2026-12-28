package com.griefprevention.historical;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Live stacks in vanilla inventories previously exposed to one custom block entity. */
public final class InventoryReferences
{
    public interface Holder
    {
        InventoryReferences gp3d$references(boolean create);
    }

    public interface Storage
    {
        void gp3d$detach(Set<ItemStack> exposed);

        // Block entities use identity equality. Vehicles supply their own stable key.
        default Object gp3d$storageKey() { return this; }

        default boolean gp3d$accessible()
        {
            BlockEntity tile = (BlockEntity) this;
            World level = Game.world(tile);
            return !tile.isRemoved() && level != null && level.isChunkLoaded(tile.x, tile.y, tile.z)
                    && MachineAccess.inventory(tile);
        }
    }

    // No strong path back to a weak key, an unloaded inventory or its world.
    private static final class Exposure extends WeakReference<Storage>
    {
        final Set<ItemStack> items = Collections.newSetFromMap(new WeakHashMap<>());

        Exposure(Storage storage) { super(storage); }
    }

    private final Map<Object, Exposure> targets = new WeakHashMap<>();

    void remember(Storage storage, ItemStack stack)
    {
        targets.computeIfAbsent(storage.gp3d$storageKey(), key -> new Exposure(storage)).items.add(stack);
    }

    public static void detach(ItemStack[] slots, Set<ItemStack> exposed)
    {
        // Bypass guarded getters and setters. A copy preserves the live slot without
        // firing block updates, changing contents or touching other stacks.
        for (int slot = 0; slot < slots.length; ++slot)
        {
            ItemStack stack = slots[slot];
            if (stack != null && exposed.contains(stack)) slots[slot] = stack.copy();
        }
    }

    void revalidate()
    {
        targets.values().removeIf(exposure -> {
            Storage target = exposure.get();
            if (target == null || exposure.items.isEmpty()) return true;
            if (target.gp3d$accessible()) return false;
            target.gp3d$detach(exposure.items);
            return true;
        });
    }
}

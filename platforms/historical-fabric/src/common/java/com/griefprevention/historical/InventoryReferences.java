package com.griefprevention.historical;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Live stacks in vanilla block inventories previously exposed to one custom block entity. */
public final class InventoryReferences
{
    public interface Holder
    {
        InventoryReferences gp3d$references(boolean create);
    }

    public interface Storage
    {
        void gp3d$detach(Set<ItemStack> exposed);
    }

    // Vanilla block entities and stacks use identity equality. A machine must not keep
    // an unloaded tile, its world or a consumed stack alive through this table.
    private final Map<BlockEntity, Set<ItemStack>> targets = new WeakHashMap<>();

    void remember(BlockEntity tile, ItemStack stack)
    {
        targets.computeIfAbsent(tile, key -> Collections.newSetFromMap(new WeakHashMap<>())).add(stack);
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
        targets.entrySet().removeIf(entry -> {
            BlockEntity tile = entry.getKey();
            Set<ItemStack> items = entry.getValue();
            if (items.isEmpty()) return true;
            World level = Game.world(tile);
            if (!tile.isRemoved() && level != null && level.isChunkLoaded(tile.x, tile.y, tile.z)
                    && MachineAccess.inventory(tile)) return false;
            ((Storage) tile).gp3d$detach(items);
            return true;
        });
    }
}

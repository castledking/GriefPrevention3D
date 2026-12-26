package com.griefprevention.historical;

import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Live vanilla chest stacks previously exposed to one custom block entity. */
public final class ChestReferences
{
    public interface Holder
    {
        ChestReferences gp3d$references(boolean create);
    }

    public interface Storage
    {
        void gp3d$detach(Set<ItemStack> exposed);
    }

    // Vanilla chests and stacks use identity equality. A machine must not keep
    // an unloaded chest, its world or a consumed stack alive through this table.
    private final Map<ChestBlockEntity, Set<ItemStack>> targets = new WeakHashMap<>();

    void remember(ChestBlockEntity chest, ItemStack stack)
    {
        targets.computeIfAbsent(chest, key -> Collections.newSetFromMap(new WeakHashMap<>())).add(stack);
    }

    void revalidate()
    {
        targets.entrySet().removeIf(entry -> {
            ChestBlockEntity chest = entry.getKey();
            Set<ItemStack> items = entry.getValue();
            if (items.isEmpty()) return true;
            World level = Game.world(chest);
            if (!chest.isRemoved() && level != null && level.isChunkLoaded(chest.x, chest.y, chest.z)
                    && MachineAccess.inventory(chest)) return false;
            ((Storage) chest).gp3d$detach(items);
            return true;
        });
    }
}

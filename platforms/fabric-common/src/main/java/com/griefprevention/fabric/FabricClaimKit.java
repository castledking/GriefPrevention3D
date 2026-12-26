package com.griefprevention.fabric;

import com.griefprevention.claims.ClaimKit;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Plans the entire kit on the server thread before writing any inventory slot. */
final class FabricClaimKit
{
    // Hotbar and main storage only. Armor and offhand are also exposed by Player.getInventory().
    private static final int STORAGE_SLOTS = 36;

    private final ClaimKit kit;
    private final ItemStack[] templates;

    private FabricClaimKit(ClaimKit kit, ItemStack[] templates)
    {
        this.kit = kit;
        this.templates = templates;
    }

    static @Nullable FabricClaimKit resolve(@NotNull ClaimKit kit, @NotNull Logger logger)
    {
        // Registries may still be empty during mod initialization. Resolve against the running game.
        ItemStack[] templates = new ItemStack[kit.items().size()];
        for (int i = 0; i < templates.length; i++)
        {
            ClaimKit.Item entry = kit.items().get(i);
            Item item = FabricSettings.lookup(entry.name()).orElse(null);
            ItemStack stack = item == null ? ItemStack.EMPTY : new ItemStack(item, 1);
            if (stack.isEmpty() || stack.getMaxStackSize() < 1)
            {
                logger.error("Unknown or unusable item {} in {}.", entry.name(), ClaimKit.PATH);
                return null;
            }
            templates[i] = stack;
        }
        return new FabricClaimKit(kit, templates);
    }

    boolean give(@NotNull Container inventory)
    {
        ItemStack[] original = new ItemStack[Math.min(STORAGE_SLOTS, inventory.getContainerSize())];
        for (int slot = 0; slot < original.length; slot++) original[slot] = inventory.getItem(slot);
        ItemStack[] planned = original.clone();
        for (int i = 0; i < templates.length; i++)
        {
            // Fill matching stacks before allocating empty slots, including across duplicate entries.
            int remaining = plan(inventory, planned, templates[i], kit.items().get(i).amount(), false);
            remaining = plan(inventory, planned, templates[i], remaining, true);
            if (remaining > 0) return false;
        }

        for (int slot = 0; slot < planned.length; slot++)
        {
            if (planned[slot] != original[slot]) inventory.setItem(slot, planned[slot]);
        }
        inventory.setChanged();
        return true;
    }

    private static int plan(Container inventory, ItemStack[] slots, ItemStack template, int remaining, boolean empty)
    {
        int limit = Math.min(template.getMaxStackSize(), inventory.getMaxStackSize());
        for (int slot = 0; slot < slots.length && remaining > 0; slot++)
        {
            ItemStack current = slots[slot];
            if (current.isEmpty() != empty || !inventory.canPlaceItem(slot, template)) continue;
            int count = current.getCount();
            if (count >= limit) continue;
            ItemStack next = template.copy();
            if (!empty)
            {
                // matches() compares count and NBT/components across all supported game versions.
                next.setCount(count);
                if (!ItemStack.matches(current, next)) continue;
            }
            int added = Math.min(remaining, limit - count);
            next.setCount(count + added);
            slots[slot] = next;
            remaining -= added;
        }
        return remaining;
    }
}

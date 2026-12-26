package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimKit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Stage a whole grant in the main inventory. Vanilla pickup can discard excess in creative mode. */
public abstract class LegacyKit<T>
{
    /** A new, untagged stack, or null for an unknown or unavailable item. */
    protected abstract T resolve(String name);
    protected abstract int count(T stack);
    protected abstract int limit(T stack);
    protected abstract boolean matches(T current, T item);
    protected abstract T copy(T item, int count);

    final BooleanSupplier prepare(ClaimKit kit, T[] inventory, Runnable changed)
    {
        List<T> items = new ArrayList<>();
        for (ClaimKit.Item entry : kit.items())
        {
            T item = resolve(entry.name());
            if (item == null || limit(item) <= 0) return null;
            items.add(item);
        }

        return () -> give(kit, items, inventory, changed);
    }

    private boolean give(ClaimKit kit, List<T> items, T[] inventory, Runnable changed)
    {
        // Replace stacks only on commit. Never mutate a shared stack, armor, cursor or open chest.
        T[] plan = Arrays.copyOf(inventory, Math.min(inventory.length, 36));
        for (int i = 0; i < items.size(); i++)
        {
            T item = items.get(i);
            int left = kit.items().get(i).amount();
            int maximum = Math.min(64, limit(item));
            for (int slot = 0; slot < plan.length && left > 0; slot++)
            {
                T current = plan[slot];
                if (current == null || !matches(current, item)) continue;
                int prior = count(current);
                if (prior <= 0 || prior >= maximum) continue;
                int amount = Math.min(left, maximum - prior);
                plan[slot] = copy(current, prior + amount);
                left -= amount;
            }
            for (int slot = 0; slot < plan.length && left > 0; slot++)
            {
                if (plan[slot] != null) continue;
                int amount = Math.min(left, maximum);
                plan[slot] = copy(item, amount);
                left -= amount;
            }
            if (left != 0) return false;
        }
        System.arraycopy(plan, 0, inventory, 0, plan.length);
        changed.run();
        return true;
    }

    /** Beta has no namespaced registry. Accept Paper tool names as well as historical Bukkit names. */
    public static int itemId(String name)
    {
        switch (name)
        {
            case "STONE": return 1;
            case "DIRT": return 3;
            case "COBBLESTONE": return 4;
            case "PLANKS": case "WOOD": return 5;
            case "GOLD_BLOCK": return 41;
            case "TORCH": return 50;
            case "CHEST": return 54;
            case "GLOWSTONE": return 89;
            case "IRON_SHOVEL": case "IRON_SPADE": return 256;
            case "IRON_PICKAXE": return 257;
            case "IRON_AXE": return 258;
            case "DIAMOND": return 264;
            case "IRON_INGOT": return 265;
            case "GOLD_INGOT": return 266;
            case "WOODEN_SHOVEL": case "WOOD_SPADE": return 269;
            case "WOODEN_PICKAXE": case "WOOD_PICKAXE": return 270;
            case "WOODEN_AXE": case "WOOD_AXE": return 271;
            case "STONE_SHOVEL": case "STONE_SPADE": return 273;
            case "STONE_PICKAXE": return 274;
            case "STONE_AXE": return 275;
            case "DIAMOND_SHOVEL": case "DIAMOND_SPADE": return 277;
            case "DIAMOND_PICKAXE": return 278;
            case "DIAMOND_AXE": return 279;
            case "STICK": return 280;
            case "GOLDEN_SHOVEL": case "GOLD_SHOVEL": case "GOLD_SPADE": return 284;
            case "GOLDEN_PICKAXE": case "GOLD_PICKAXE": return 285;
            case "GOLDEN_AXE": case "GOLD_AXE": return 286;
            case "BREAD": return 297;
            case "BUCKET": return 325;
            case "COMPASS": return 345;
            case "BONE": return 352;
            default:
                if (name.isEmpty() || name.length() > 5 || !name.chars().allMatch(Character::isDigit)) return -1;
                int id = Integer.parseInt(name);
                return id > 0 && id <= Short.MAX_VALUE ? id : -1;
        }
    }
}

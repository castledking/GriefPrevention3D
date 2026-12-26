package me.ryanhamshire.GriefPrevention;

import com.griefprevention.claims.ClaimKit;
import com.griefprevention.claims.ClaimKitCooldown;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A validated kit snapshot, replaced on reload. Never hand its templates to a live inventory. */
final class BukkitClaimKit
{
    private final List<ItemStack> templates = new ArrayList<>();
    private final long delaySeconds;

    BukkitClaimKit(ClaimKit kit, long delaySeconds)
    {
        this.delaySeconds = delaySeconds;
        for (ClaimKit.Item entry : kit.items())
        {
            Material type = Material.getMaterial(entry.name());
            if (type == null && entry.name().equals("GOLDEN_SHOVEL")) type = Material.getMaterial("GOLD_SPADE");
            if (type == null && entry.name().equals("GOLD_SPADE")) type = Material.getMaterial("GOLDEN_SHOVEL");
            if (type == null || entry.name().startsWith("LEGACY_") || !isItem(type))
                throw new IllegalArgumentException(ClaimKit.PATH + ": unavailable item " + entry.name());
            templates.add(new ItemStack(type, entry.amount()));
        }
    }

    private static boolean isItem(Material type)
    {
        try
        {
            return type.isItem();
        }
        catch (NoSuchMethodError legacy)
        {
            // Before 1.13 a Bukkit ItemStack could represent a block with no item form.
            // Let the server check the native item conversion in an unattached inventory.
            Inventory probe = Bukkit.createInventory(null, 9);
            probe.setItem(0, new ItemStack(type));
            ItemStack actual = probe.getItem(0);
            return actual != null && actual.getType() == type;
        }
    }

    boolean disabled()
    {
        return templates.isEmpty();
    }

    long grant(UUID player, PlayerInventory inventory, boolean bypass) throws IOException
    {
        return ClaimKitCooldown.grant(Paths.get(DataStore.dataLayerFolderPath), player, bypass ? 0 : delaySeconds,
                () -> deliver(inventory));
    }

    boolean deliver(PlayerInventory inventory)
    {
        // Only the first 36 slots are ordinary storage across 1.7.10 through modern Bukkit.
        // Plan on copies so a late overflow cannot leave a partial kit, even in existing stacks.
        ItemStack[] before = new ItemStack[Math.min(36, inventory.getSize())];
        for (int i = 0; i < before.length; i++) before[i] = inventory.getItem(i);
        ItemStack[] after = before.clone();
        for (ItemStack template : templates)
        {
            int left = template.getAmount();
            int limit = Math.min(template.getMaxStackSize(), inventory.getMaxStackSize());
            for (int i = 0; left > 0 && i < after.length; i++)
            {
                ItemStack slot = after[i];
                if (slot == null || slot.getAmount() >= limit || !slot.isSimilar(template)) continue;
                int count = Math.min(left, limit - slot.getAmount());
                after[i] = slot.clone();
                after[i].setAmount(slot.getAmount() + count);
                left -= count;
            }
            for (int i = 0; left > 0 && i < after.length; i++)
            {
                if (after[i] != null && after[i].getType() != Material.AIR) continue;
                int count = Math.min(left, limit);
                after[i] = template.clone();
                after[i].setAmount(count);
                left -= count;
            }
            if (left > 0) return false;
        }

        // Commands run on the player's owning thread, including on Folia.
        for (int i = 0; i < after.length; i++)
        {
            if (after[i] != before[i]) inventory.setItem(i, after[i]);
        }
        return true;
    }
}

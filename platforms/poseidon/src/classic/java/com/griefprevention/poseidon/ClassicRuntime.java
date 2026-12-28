package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyKit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Annotation-era Bukkit before the account-profile API. No versioned CraftBukkit or NMS references. */
@SuppressWarnings("deprecation")
public final class ClassicRuntime extends EarlyBukkit
{
    private final ClassicProtection protection = new ClassicProtection(this);

    public ClassicRuntime(JavaPlugin host)
    {
        super(host, host.getServer().getWorlds().get(0).getMaxHeight() - 1);
    }

    @Override String adapterName() { return "Classic Bukkit"; }

    @Override void registerLogin()
    {
        host.getServer().getPluginManager().registerEvent(PlayerLoginEvent.class, this, EventPriority.HIGHEST,
                (listener, raw) -> {
                    if (!ready) ((PlayerLoginEvent) raw).disallow(PlayerLoginEvent.Result.KICK_OTHER, "Claim protection unavailable");
                }, host);
    }

    @Override void registerProtection()
    {
        host.getServer().getPluginManager().registerEvents(protection, host);
        protection.registerOptional();
        new ClassicEntityProtection(this, protection).register();
    }

    @Override boolean solid(World world, int x, int y, int z)
    {
        // Material.isSolid did not exist in the first builds with annotated events.
        switch (world.getBlockTypeIdAt(x, y, z))
        {
            case 0: case 6: case 31: case 32: case 37: case 38: case 39: case 40:
            case 50: case 51: case 55: case 59: case 78: case 106: case 175:
                return false;
            default: return true;
        }
    }

    @Override byte data(Block block) { return block.getData(); }

    @Override BooleanSupplier shovelInSlot(Player player, int slot)
    {
        ItemStack stack = player.getInventory().getItem(slot);
        if (stack == null || stack.getAmount() < 1 || stack.getTypeId() != settings.modificationToolId) return null;
        // CraftInventory may return a new wrapper on each read.
        ItemStack original = new ItemStack(stack);
        return () -> original.equals(player.getInventory().getItem(slot));
    }

    @Override void refreshHand(Player player) { player.updateInventory(); }
    @Override void closeWindows() { players.keySet().forEach(protection::closeWindow); }
    @Override void recheckWindows() { players.keySet().forEach(protection::recheck); }

    private static final LegacyKit<ItemStack> KIT = new LegacyKit<ItemStack>()
    {
        @Override protected ItemStack resolve(String name)
        {
            int id = itemId(name);
            Material material = id < 0 ? Material.matchMaterial(name) : Material.getMaterial(id);
            return material == null || material == Material.AIR ? null : new ItemStack(material, 1);
        }

        @Override protected int count(ItemStack item) { return item.getAmount(); }
        @Override protected int limit(ItemStack item) { return item.getMaxStackSize(); }
        @Override protected boolean matches(ItemStack current, ItemStack item)
        {
            // Don't replace existing named, enchanted or modded stacks with an untagged copy.
            return false;
        }
        @Override protected ItemStack copy(ItemStack item, int count) { return new ItemStack(item.getType(), count); }
    };

    @Override void giveKit(Player player, String[] args)
    {
        // Bukkit returns a snapshot. Commit the staged main inventory only after the entire kit fits.
        Map<Player, ItemStack[]> staged = new IdentityHashMap<>();
        send(player, claims.giveKit(player, players, args, player.hasPermission("griefprevention.claimkit.others"),
                player.hasPermission("griefprevention.claimkit.bypass"), KIT,
                target -> staged.computeIfAbsent(target, p -> p.getInventory().getContents()), target -> {
                    target.getInventory().setContents(staged.get(target));
                    refreshHand(target);
                }, EarlyBukkit::send));
    }
}

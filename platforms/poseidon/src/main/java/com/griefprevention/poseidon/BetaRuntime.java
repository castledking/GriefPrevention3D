package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyKit;
import net.minecraft.server.Item;
import net.minecraft.server.ItemStack;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;


/** Bukkit's pre-annotation event adapter, shared by the standalone and embedded plugin entry points. */
public final class BetaRuntime extends EarlyBukkit
{
    private BetaInventory inventory;
    private BetaWindows windows;

    public BetaRuntime(JavaPlugin host)
    {
        super(host, 127);
    }

    @Override String adapterName() { return "Beta"; }

    private static final LegacyKit<ItemStack> KIT = new LegacyKit<ItemStack>()
    {
        @Override protected ItemStack resolve(String name)
        {
            int id = itemId(name);
            if (id < 0)
            {
                Material material = Material.getMaterial(name);
                if (material == null) return null;
                id = material.getId();
            }
            return id > 0 && id < Item.byId.length && Item.byId[id] != null ? new ItemStack(id, 1, 0) : null;
        }

        @Override protected int count(ItemStack stack) { return stack.count; }
        @Override protected int limit(ItemStack stack) { return stack.getMaxStackSize(); }

        @Override protected boolean matches(ItemStack current, ItemStack item)
        {
            return current.id == item.id && current.getData() == 0;
        }

        @Override protected ItemStack copy(ItemStack item, int count)
        {
            return new ItemStack(item.id, count, 0);
        }
    };

    @Override void registerLogin()
    {
        host.getServer().getPluginManager().registerEvent(Event.Type.PLAYER_LOGIN, this, (listener, raw) -> {
            if (!ready) ((PlayerLoginEvent) raw).disallow(PlayerLoginEvent.Result.KICK_OTHER, "Claim protection unavailable");
        }, Event.Priority.Highest, host);
    }

    @Override void registerProtection()
    {
        host.getServer().getPluginManager().registerEvent(Event.Type.PLAYER_COMMAND_PREPROCESS, this,
                (listener, event) -> aliases((PlayerCommandPreprocessEvent) event), Event.Priority.Highest, host);
        inventory = new BetaInventory();
        host.getServer().getPluginManager().registerEvent(Event.Type.PLAYER_ITEM_HELD, this, (listener, raw) -> {
            PlayerItemHeldEvent change = (PlayerItemHeldEvent) raw;
            shovel.switchSlot(change.getPlayer(), change.getPreviousSlot(), change.getNewSlot());
        }, Event.Priority.Monitor, host);
        windows = new BetaWindows(claims, inventory);
        new BetaProtection(this, claims, windows).register();

        host.getServer().getPluginManager().registerEvent(Event.Type.VEHICLE_MOVE, this,
                (listener, event) -> windows.moved((VehicleMoveEvent) event, players), Event.Priority.Highest, host);
        for (Event.Type type : new Event.Type[]{Event.Type.PLAYER_TELEPORT, Event.Type.PLAYER_PORTAL})
            host.getServer().getPluginManager().registerEvent(type, this,
                    (listener, event) -> windows.teleport((PlayerTeleportEvent) event), Event.Priority.Monitor, host);
        host.getServer().getPluginManager().registerEvent(Event.Type.PLAYER_JOIN, this,
                (listener, event) -> join(((PlayerJoinEvent) event).getPlayer()), Event.Priority.Lowest, host);
        host.getServer().getPluginManager().registerEvent(Event.Type.PLAYER_QUIT, this,
                (listener, event) -> quit(((PlayerQuitEvent) event).getPlayer()), Event.Priority.Monitor, host);
    }

    @Override void giveKit(Player player, String[] args)
    {
        send(player, claims.giveKit(player, players, args, player.hasPermission("griefprevention.claimkit.others"),
                player.hasPermission("griefprevention.claimkit.bypass"), KIT,
                inventory::items, inventory::update, BetaRuntime::send));
    }

    @Override java.util.function.BooleanSupplier shovelInSlot(Player player, int slot)
    {
        ItemStack tool = inventory.items(player)[slot];
        if (tool == null || tool.count <= 0 || tool.id != settings.modificationToolId) return null;
        return () -> inventory.items(player)[slot] == tool && tool.count > 0;
    }

    @Override void refreshHand(Player player) { inventory.refreshHand(player); }

    @Override void closeWindows()
    {
        if (windows != null) players.keySet().forEach(windows::closeGuarded);
    }

    @Override
    void recheckWindows()
    {
        players.forEach(windows::recheck);
    }

    @Override byte data(org.bukkit.block.Block block) { return BetaBlocks.data(block); }

    @Override boolean solid(World world, int x, int y, int z)
    {
        // Beta's Bukkit Material lacks isSolid. Use the same server block table as the world.
        int type = world.getBlockTypeIdAt(x, y, z);
        net.minecraft.server.Block[] blocks = net.minecraft.server.Block.byId;
        if (type <= 0 || type >= blocks.length || blocks[type] == null) return false;
        net.minecraft.server.Material material = blocks[type].material;
        return material.isSolid() || material.isLiquid();
    }

}

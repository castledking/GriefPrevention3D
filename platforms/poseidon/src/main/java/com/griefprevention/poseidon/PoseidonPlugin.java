package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.legacy.LegacyKit;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.messages.MessageKey;
import net.minecraft.server.EntityPlayer;
import net.minecraft.server.Item;
import net.minecraft.server.ItemStack;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public final class PoseidonPlugin extends JavaPlugin implements Listener
{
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

    private final Map<Player, UUID> players = new IdentityHashMap<>();
    private BetaInspection inspection;
    private BetaShovel shovel;
    private BetaSettings settings;
    private BetaIdentity identity;
    private LegacyClaims claims;
    private BetaWindows windows;
    private boolean ready;

    @Override
    public void onEnable()
    {
        // Old Bukkit leaves a plugin enabled when onEnable throws. Refuse logins on an unreadable
        // store or a missing required hook, instead of silently letting players into unprotected land.
        getServer().getPluginManager().registerEvent(Event.Type.PLAYER_LOGIN, this, (listener, raw) -> {
            if (!ready) ((PlayerLoginEvent) raw).disallow(PlayerLoginEvent.Result.KICK_OTHER, "Claim protection unavailable");
        }, Event.Priority.Highest, this);
        try
        {
            BetaIdentity.Store store = BetaIdentity.open(Paths.get(""), getDataFolder().toPath(), getServer().getOnlineMode());
            identity = store.identity;
            Path data = store.folder;
            settings = BetaSettings.load(data);
            claims = new LegacyClaims(data, 0, 127, settings.messages);
            claims.commands.enableShovelModes();
            if (claims.commands.registeredNames().stream().anyMatch(claims.commands::isKitAlias))
            {
                getServer().getPluginManager().registerEvent(Event.Type.PLAYER_COMMAND_PREPROCESS, this,
                        (listener, event) -> kitAlias((PlayerCommandPreprocessEvent) event), Event.Priority.Highest, this);
            }
            inspection = new BetaInspection(this, claims, settings);
            shovel = new BetaShovel(this, claims, settings, inspection);
            getServer().getPluginManager().registerEvent(Event.Type.PLAYER_ITEM_HELD, this, (listener, raw) -> {
                PlayerItemHeldEvent change = (PlayerItemHeldEvent) raw;
                shovel.switchSlot(change.getPlayer(), change.getPreviousSlot(), change.getNewSlot());
            }, Event.Priority.Monitor, this);
            windows = new BetaWindows(claims);
            new BetaProtection(this, claims, windows).register();

            getServer().getPluginManager().registerEvent(Event.Type.VEHICLE_MOVE, this,
                    (listener, event) -> windows.moved((VehicleMoveEvent) event, players), Event.Priority.Highest, this);
            for (Event.Type type : new Event.Type[]{Event.Type.PLAYER_TELEPORT, Event.Type.PLAYER_PORTAL})
                getServer().getPluginManager().registerEvent(type, this,
                        (listener, event) -> windows.teleport((PlayerTeleportEvent) event), Event.Priority.Monitor, this);
            getServer().getPluginManager().registerEvent(Event.Type.PLAYER_JOIN, this,
                    (listener, event) -> join(((PlayerJoinEvent) event).getPlayer()), Event.Priority.Lowest, this);
            getServer().getPluginManager().registerEvent(Event.Type.PLAYER_QUIT, this,
                    (listener, event) -> quit(((PlayerQuitEvent) event).getPlayer()), Event.Priority.Monitor, this);
            for (Player player : getServer().getOnlinePlayers()) join(player);
            getServer().getScheduler().scheduleSyncRepeatingTask(this, () -> {
                for (UUID id : players.values()) claims.accrue(id);
            }, 1200L, 1200L);
            getServer().getScheduler().scheduleSyncRepeatingTask(this, () -> {
                if (claims.recheckIgnoring()) players.forEach(windows::recheck);
                players.forEach(shovel::tick);
            }, 1L, 1L);
            ready = true;
            getServer().getLogger().info("[GP3D] Beta protection active (identity " + identity + ")");
            if (identity == BetaIdentity.NAME)
                getServer().getLogger().warning("[GP3D] Exact names own claims. Require authentication before allowing play.");
        }
        catch (IOException | RuntimeException | LinkageError failure)
        {
            getServer().getLogger().log(Level.SEVERE, "[GP3D] Claim protection unavailable, refusing logins", failure);
            for (Player player : getServer().getOnlinePlayers()) player.kickPlayer("Claim protection unavailable");
        }
    }

    @Override
    public void onDisable()
    {
        ready = false;
        getServer().getScheduler().cancelTasks(this);
        if (inspection != null) inspection.close();
        if (windows != null) players.keySet().forEach(windows::closeGuarded);
        for (UUID id : players.values()) claims.quit(id);
        players.clear();
    }

    private void join(Player player)
    {
        try
        {
            UUID id = identity.resolve(player);
            players.values().removeIf(id::equals);
            players.put(player, id);
            claims.join(id, player.getName(),
                    () -> id.equals(actor(player)) && player.hasPermission("griefprevention.ignoreclaims"),
                    () -> id.equals(actor(player)) && player.hasPermission("griefprevention.adminclaims"));
        }
        catch (IllegalArgumentException invalid)
        {
            if (invalid.getCause() != null)
                getServer().getLogger().log(Level.WARNING, "[GP3D] Account provider failed", invalid.getCause());
            player.kickPlayer("Invalid claim identity");
        }
    }

    private void quit(Player player)
    {
        inspection.quit(player);
        shovel.cancel(player);
        UUID id = players.remove(player);
        if (id != null) claims.quit(id);
    }

    UUID actor(Player player)
    {
        return players.get(player);
    }

    private void kitAlias(PlayerCommandPreprocessEvent event)
    {
        String message = event.getMessage();
        if (event.isCancelled() || !message.startsWith("/")) return;
        int end = message.indexOf(' ');
        String label = message.substring(1, end < 0 ? message.length() : end);
        // Preserve commands owned by other plugins and dispatch through the usual permission check.
        if (claims.commands.isKitAlias(label) && getServer().getPluginCommand(label) == null)
        {
            // Original CraftBukkit reads cancellation, but dispatches the unedited chat packet.
            event.setCancelled(true);
            getServer().dispatchCommand(event.getPlayer(), "claimkit" + (end < 0 ? "" : message.substring(end)));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args)
    {
        if (!(sender instanceof Player))
        {
            sender.sendMessage("Use /claim in game.");
            return true;
        }
        Player player = (Player) sender;
        Location at = player.getLocation();
        if (!ready) { denyCommand(player); return true; }
        int scroll = LegacyScroll.commandLength(new String[]{command.getName(), args.length == 0 ? "" : args[0]});
        if (scroll > 0)
        {
            if (actor(player) == null || !BetaScroll.permitted(player)) denyCommand(player);
            else if (args.length == scroll - 1) shovel.startScroll(player, actor(player));
            else if (args.length == scroll && "cancel".equalsIgnoreCase(args[scroll - 1]))
            {
                if (!shovel.cancelScroll(player)) send(player, "§e" + settings.messages.text(MessageKey.SCROLL_RESIZE_CANCELLED));
            }
            else send(player, "§e/sr [cancel]");
            return true;
        }
        String[] action = claims.commands.resolve(command.getName(), args, at.getYaw(), at.getPitch());
        if (action == null) return false;
        if (actor(player) != null && player.hasPermission("griefprevention.claims"))
        {
            if (action.length == 1 && "show".equals(action[0])) inspection.inspect(player, at, false);
            else execute(player, at, action);
        }
        else denyCommand(player);
        return true;
    }

    // Check the normalized action so a subcommand cannot bypass a denied shortcut.
    private static String permission(String[] action)
    {
        if (action.length == 0) return "claims";
        switch (action[0])
        {
            case "kit": return "claimkit";
            case "claim": case "3d": return "createclaims";
            case "basicmode": return "basicclaims";
            case "shape": return "shapedclaims";
            case "sub": return action.length == 3 ? "3dsubdivideclaims" : "subdivideclaims";
            case "subshape": return "shapedsubdivideclaims";
            case "trust":
                if (action.length == 3)
                {
                    if ("access".equalsIgnoreCase(action[2])) return "accesstrust";
                    if ("container".equalsIgnoreCase(action[2])) return "containertrust";
                    if ("manage".equalsIgnoreCase(action[2])) return "managetrust";
                }
                return "trust";
            case "untrust": case "trustlist": return action[0];
            case "list": return "claimslist";
            case "delete": return "abandonclaim";
            case "restrict": return "restrictsubclaim";
            case "pvp": return "claimpvp";
            case "resize": case "expand": case "extend": return "extendclaim";
            case "merge": return "mergeclaims";
            default: return "claims";
        }
    }

    private void denyCommand(Player player)
    {
        if (settings != null) send(player, "§c" + settings.message("NoPermissionForCommand", "You don't have permission to do that."));
    }

    boolean useTool(Player player, Location target, int type)
    {
        if (settings.toolId != type && settings.modificationToolId != type) return false;
        UUID id = actor(player);
        if (id == null || !player.hasPermission("griefprevention.claims")) denyCommand(player);
        else if (settings.toolId == type)
            inspection.inspect(player, target, player.isSneaking() && player.hasPermission("griefprevention.visualizenearbyclaims"));
        else if (shovel.click(player, id, target)) recheckWindows();
        return true;
    }

    boolean scrollClick(Player player, boolean apply)
    {
        return apply ? shovel.applyScroll(player) : shovel.cancelScroll(player);
    }

    void recheckWindows()
    {
        players.forEach(windows::recheck);
    }

    void denied(Player player, Location at, MessageKey reason)
    {
        if (actor(player) != null) inspection.denied(player, at, reason);
    }

    private void execute(Player player, Location at, String[] args)
    {
        UUID id = actor(player);
        String staffPermission = LegacyCommands.staffPermission(args);
        String required = staffPermission == null ? permission(args) : staffPermission;
        boolean mode = args.length == 2 && "mode".equals(args[0]);
        if (!player.hasPermission("griefprevention." + required)
                || (mode && !BetaShovel.canDraw(player, LegacyShovelMode.fromCommand(args[1]))))
        {
            denyCommand(player);
            return;
        }
        if (args.length > 0 && "kit".equals(args[0]))
        {
            send(player, claims.giveKit(player, players, args, player.hasPermission("griefprevention.claimkit.others"),
                    player.hasPermission("griefprevention.claimkit.bypass"), KIT,
                    target -> ((CraftPlayer) target).getHandle().inventory.items, target -> {
                        EntityPlayer handle = ((CraftPlayer) target).getHandle();
                        handle.inventory.update();
                        handle.updateInventory(handle.activeContainer);
                    }, PoseidonPlugin::send));
            return;
        }
        World world = at.getWorld();
        // Standalone staff commands may be delegated individually. Only adminclaims
        // grants administrative ownership during ordinary claim and trust edits.
        boolean authorized = staffPermission != null || player.hasPermission("griefprevention.adminclaims");
        boolean success = claims.command(id, authorized,
                world.getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), args,
                message -> send(player, message), ignored -> {});
        // A previously accessible inventory can become protected on creation,
        // subdivision, resize or a change in trust. Close it before the next client click.
        if (success && (mode || LegacyCommands.changesAccess(args) || "adminmode".equals(args[0]) || "basicmode".equals(args[0])))
        {
            shovel.resetSelection(player);
            if (LegacyCommands.changesAccess(args)) recheckWindows();
        }
    }

    static void send(Player player, String message)
    {
        LegacyMessages.sendBeta(message, player::sendMessage);
    }
}

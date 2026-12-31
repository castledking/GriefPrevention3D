package com.griefprevention.poseidon;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.legacy.LegacyMessages;
import com.griefprevention.legacy.LegacyScroll;
import com.griefprevention.legacy.LegacyShovelMode;
import com.griefprevention.messages.MessageKey;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;

/** Shared claims, permissions and tools for the name-based Bukkit generations. */
public abstract class EarlyBukkit implements CommandExecutor, AutoCloseable, Listener
{
    final JavaPlugin host;
    final int maxY;

    EarlyBukkit(JavaPlugin host, int maxY)
    {
        this.host = host;
        this.maxY = maxY;
    }

    abstract String adapterName();
    abstract void registerLogin();
    abstract void registerProtection();
    abstract void giveKit(Player player, String[] args);
    abstract BooleanSupplier shovelInSlot(Player player, int slot);
    abstract void refreshHand(Player player);
    abstract void recheckWindows();
    abstract void closeWindows();
    abstract boolean solid(World world, int x, int y, int z);
    abstract byte data(Block block);

    final Map<Player, UUID> players = new IdentityHashMap<>();
    BetaInspection inspection;
    BetaShovel shovel;
    BetaSettings settings;
    private BetaIdentity identity;
    LegacyClaims claims;
    boolean ready;

    final Block partner(Block b, int id)
    {
        if (id != 26 && id != 64 && id != 71) return null;
        int data = data(b);
        int offset = (data & 8) == 0 ? 1 : -1;
        if (id != 26) return b.getRelative(0, offset, 0);
        switch (data & 3)
        {
            case 0: return b.getRelative(0, 0, offset);
            case 1: return b.getRelative(-offset, 0, 0);
            case 2: return b.getRelative(0, 0, -offset);
            default: return b.getRelative(offset, 0, 0);
        }
    }

    final boolean nearClaim(Location at, float strength, int offset)
    {
        // In air each ray spends 0.75 energy per block and starts at up to 1.3 times
        // the blast strength. Bound the query even for a plugin-supplied explosion.
        if (!Float.isFinite(strength) || strength < 0 || strength > 64) return true;
        int r = (int) Math.ceil(2 * strength) + offset;
        int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
        return claims.intersects(at.getWorld().getName(), ClaimBounds.rectangle(
                x - r, y - r, z - r, x + r, y + r, z + r));
    }

    public final void enable()
    {
        // Old Bukkit leaves a plugin enabled when onEnable throws. Refuse logins on an unreadable
        // store or a missing required hook, instead of silently letting players into unprotected land.
        registerLogin();
        try
        {
            // The former standalone plugin used this sibling regardless of the host plugin's current name.
            Path previous = host.getDataFolder().toPath().resolveSibling("GriefPrevention3D-Beta");
            BetaIdentity.Store store = BetaIdentity.open(Paths.get(""), previous, host.getServer().getOnlineMode());
            identity = store.identity;
            Path data = store.folder;
            settings = BetaSettings.load(data);
            claims = new LegacyClaims(data, 0, maxY, settings.messages);
            claims.commands.enableShovelModes();
            inspection = new BetaInspection(this, claims, settings);
            shovel = new BetaShovel(this, claims, settings, inspection);
            registerProtection();
            for (Player player : host.getServer().getOnlinePlayers()) join(player);
            host.getServer().getScheduler().scheduleSyncRepeatingTask(host, () -> {
                for (UUID id : players.values()) claims.accrue(id);
            }, 1200L, 1200L);
            host.getServer().getScheduler().scheduleSyncRepeatingTask(host, () -> {
                if (claims.recheckIgnoring()) recheckWindows();
                players.forEach(shovel::tick);
            }, 1L, 1L);
            ready = true;
            host.getServer().getLogger().info("[GP3D] " + adapterName() + " protection active (identity " + identity + ")");
            if (identity == BetaIdentity.NAME)
                host.getServer().getLogger().warning("[GP3D] Exact names own claims. Require authentication before allowing play.");
        }
        catch (IOException | RuntimeException | LinkageError failure)
        {
            host.getServer().getLogger().log(Level.SEVERE, "[GP3D] Claim protection unavailable, refusing logins", failure);
            for (Player player : host.getServer().getOnlinePlayers()) player.kickPlayer("Claim protection unavailable");
        }
    }

    @Override
    public void close()
    {
        ready = false;
        host.getServer().getScheduler().cancelTasks(host);
        if (inspection != null) inspection.close();
        closeWindows();
        for (UUID id : players.values()) claims.quit(id);
        players.clear();
    }

    final void join(Player player)
    {
        try
        {
            UUID id = identity.resolve(player);
            players.values().removeIf(id::equals);
            players.put(player, id);
            claims.join(id, player.getName(),
                    () -> id.equals(actor(player)) && player.hasPermission("griefprevention.ignoreclaims"),
                    () -> id.equals(actor(player)) && player.hasPermission("griefprevention.adminclaims"),
                    () -> id.equals(actor(player)) && player.hasPermission("griefprevention.claims")
                            && player.hasPermission("griefprevention.3dclaims"));
        }
        catch (IllegalArgumentException invalid)
        {
            if (invalid.getCause() != null)
                host.getServer().getLogger().log(Level.WARNING, "[GP3D] Account provider failed", invalid.getCause());
            player.kickPlayer("Invalid claim identity");
        }
    }

    final void quit(Player player)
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

    final boolean allowDrop(PlayerDropItemEvent event)
    {
        Player player = event.getPlayer();
        if (!scrollClick(player, false)) return true;
        // Q removes one item from the hand before this event. A cursor drop can contain an
        // entire stack. Original CraftBukkit returns only one item when such a drop is vetoed.
        org.bukkit.inventory.ItemStack dropped = event.getItemDrop().getItemStack();
        if (dropped.getAmount() != 1) return true;
        org.bukkit.inventory.ItemStack hand = player.getItemInHand();
        // Only cancel if the host can put the item back. A full inventory may have no room
        // for an unrelated item dropped from the cursor.
        if (hand == null || hand.getTypeId() == 0) return false;
        return hand.getTypeId() != dropped.getTypeId() || hand.getDurability() != dropped.getDurability()
                || hand.getAmount() >= hand.getMaxStackSize();
    }

    final void aliases(PlayerCommandPreprocessEvent event)
    {
        String message = event.getMessage();
        if (event.isCancelled() || !message.startsWith("/")) return;
        int end = message.indexOf(' ');
        String label = message.substring(1, end < 0 ? message.length() : end);
        // Preserve commands owned by other plugins and dispatch through the usual permission check.
        String target;
        if ("create".equalsIgnoreCase(label)) target = "claim create";
        else if ("shapedsubdivide3d".equalsIgnoreCase(label) || "3dshapedsubdivideclaim".equalsIgnoreCase(label))
            target = "3dshapedsubdivideclaims";
        else if (claims.commands.isKitAlias(label)) target = "claimkit";
        else return;
        if (host.getServer().getPluginCommand(label) == null)
        {
            // Original CraftBukkit reads cancellation, but dispatches the unedited chat packet.
            event.setCancelled(true);
            host.getServer().dispatchCommand(event.getPlayer(), target + (end < 0 ? "" : message.substring(end)));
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
        boolean sized = args.length >= 3 && "claim".equals(args[0]);
        if (!player.hasPermission("griefprevention." + required)
                || (sized && args.length == 4 && !player.hasPermission("griefprevention.3dclaims"))
                || (mode && !BetaShovel.canDraw(player, LegacyShovelMode.fromCommand(args[1]))))
        {
            denyCommand(player);
            return;
        }
        if (args.length > 0 && "kit".equals(args[0]))
        {
            giveKit(player, args);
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
            if (sized)
            {
                ClaimSnapshot created = claims.at(world.getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
                if (created != null) inspection.preview(player, created, at.getBlockY());
            }
            if (LegacyCommands.changesAccess(args)) recheckWindows();
        }
    }

    static void send(Player player, String message)
    {
        LegacyMessages.sendBeta(message, player::sendMessage);
    }
}

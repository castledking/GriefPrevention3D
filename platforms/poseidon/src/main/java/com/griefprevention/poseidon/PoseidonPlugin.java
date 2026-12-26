package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.messages.MessageKey;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public final class PoseidonPlugin extends JavaPlugin implements Listener
{
    private final Map<Player, UUID> players = new IdentityHashMap<>();
    private BetaInspection inspection;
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
            Path folder = getDataFolder().toPath();
            identity = BetaIdentity.load(folder, getServer().getOnlineMode());
            Path data = folder.resolve("data");
            settings = BetaSettings.load(data);
            claims = new LegacyClaims(data, 0, 127, new BetaMessages(settings));
            inspection = new BetaInspection(this, claims, settings);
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
            inspection.remember(id, player.getName());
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
        UUID id = players.remove(player);
        if (id != null) claims.quit(id);
    }

    UUID actor(Player player)
    {
        return players.get(player);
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
        String[] action = LegacyCommands.parse(command.getName(), args, at.getYaw(), at.getPitch());
        if (action == null) return false;
        if (ready && actor(player) != null && player.hasPermission("griefprevention.claims"))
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

    boolean investigate(Player player, Location target, int type)
    {
        if (settings.toolId != type) return false;
        if (actor(player) != null && player.hasPermission("griefprevention.claims"))
            inspection.inspect(player, target, player.isSneaking() && player.hasPermission("griefprevention.visualizenearbyclaims"));
        else denyCommand(player);
        return true;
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
        if (!player.hasPermission("griefprevention." + required))
        {
            denyCommand(player);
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
        if (success && LegacyCommands.changesAccess(args)) players.forEach(windows::recheck);
    }

    static void send(Player player, String message)
    {
        // Leave room for a carried color code. Never split a code or a UTF-16 pair.
        for (String line : BetaSettings.color(message).split("\\r?\\n"))
        {
            String color = "";
            for (int start = 0; start < line.length();)
            {
                int end = Math.min(start + 119 - color.length(), line.length());
                char last = line.charAt(end - 1);
                if (end < line.length() && (last == '§' || Character.isHighSurrogate(last))) end--;
                String part = color + line.substring(start, end);
                player.sendMessage(part);
                int code = part.lastIndexOf('§');
                if (code >= 0 && code + 1 < part.length()) color = part.substring(code, code + 2);
                start = end;
            }
        }
    }
}

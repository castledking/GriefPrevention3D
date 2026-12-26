package com.griefprevention.poseidon;

import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyCommands;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.protection.BlockPoint;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public final class PoseidonPlugin extends JavaPlugin implements Listener
{
    private final Map<Player, UUID> players = new IdentityHashMap<>();
    private final Map<Player, Runnable> previews = new IdentityHashMap<>();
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
            claims = new LegacyClaims(folder.resolve("data"), 0, 127);
            windows = new BetaWindows(claims);
            new BetaProtection(this, claims).register();

            getServer().getPluginManager().registerEvent(Event.Type.VEHICLE_MOVE, this,
                    (listener, event) -> windows.moved((VehicleMoveEvent) event, players), Event.Priority.Highest, this);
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
        for (Runnable restore : previews.values()) restore.run();
        previews.clear();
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
        previews.remove(player);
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
        execute(player, at, action);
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

    void execute(Player player, Location at, String[] args)
    {
        UUID id = actor(player);
        if (!ready || id == null || !player.hasPermission("griefprevention.claims")) return;
        String staffPermission = LegacyCommands.staffPermission(args);
        String required = staffPermission == null ? permission(args) : staffPermission;
        if (!player.hasPermission("griefprevention." + required))
        {
            send(player, "You lack permission to use this command.");
            return;
        }
        World world = at.getWorld();
        Map<BlockPoint, LegacyMarker> points = new LinkedHashMap<>();
        // Standalone staff commands may be delegated individually. Only adminclaims
        // grants administrative ownership during ordinary claim and trust edits.
        boolean authorized = staffPermission != null || player.hasPermission("griefprevention.adminclaims");
        boolean success = claims.commandWithMarkers(id, authorized,
                world.getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(), args,
                message -> send(player, message), points::put, (x, y, z) -> solid(world, x, y, z));
        // A previously accessible inventory can become protected on creation,
        // subdivision, resize or a change in trust. Close it before the next client click.
        if (success && LegacyCommands.changesAccess(args)) players.forEach(windows::recheck);
        if (args.length > 0 && "show".equalsIgnoreCase(args[0])) show(player, world, points);
    }

    private static boolean solid(World world, int x, int y, int z)
    {
        if (y < 0 || y > 127 || !world.isChunkLoaded(x >> 4, z >> 4)) return false;
        // Beta's Bukkit Material lacks isSolid. Use the same server block table as the world.
        int type = world.getBlockTypeIdAt(x, y, z);
        net.minecraft.server.Block[] blocks = net.minecraft.server.Block.byId;
        if (type <= 0 || type >= blocks.length || blocks[type] == null) return false;
        net.minecraft.server.Material material = blocks[type].material;
        return material.isSolid() || material.isLiquid();
    }

    private static void send(Player player, String message)
    {
        // The Beta client rejects chat packets longer than 119 UTF-16 code units.
        for (int from = 0; from < message.length(); from += 119)
            player.sendMessage(message.substring(from, Math.min(message.length(), from + 119)));
    }

    private void show(Player player, World world, Map<BlockPoint, LegacyMarker> points)
    {
        Runnable previous = previews.remove(player);
        if (previous != null) previous.run();
        points.keySet().removeIf(point -> point.y() < 0 || point.y() > 127
                || !world.isChunkLoaded(point.x() >> 4, point.z() >> 4));
        if (points.isEmpty()) return;
        points.forEach((point, marker) -> player.sendBlockChange(
                new Location(world, point.x(), point.y(), point.z()), marker.blockId(41), (byte) 0));
        Runnable restore = () -> {
            if (player.getWorld() != world) return;
            for (BlockPoint point : points.keySet())
            {
                if (!world.isChunkLoaded(point.x() >> 4, point.z() >> 4)) continue;
                Block block = world.getBlockAt(point.x(), point.y(), point.z());
                player.sendBlockChange(block.getLocation(), block.getTypeId(), block.getData());
            }
        };
        previews.put(player, restore);
        getServer().getScheduler().scheduleSyncDelayedTask(this, () -> {
            if (previews.remove(player, restore)) restore.run();
        }, 200L);
    }
}

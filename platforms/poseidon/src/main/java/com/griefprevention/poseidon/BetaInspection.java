package com.griefprevention.poseidon;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.legacy.LegacyClaims;
import com.griefprevention.legacy.LegacyMarker;
import com.griefprevention.legacy.LegacyOutline;
import com.griefprevention.messages.MessageKey;
import com.griefprevention.protection.BlockPoint;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.griefprevention.poseidon.PoseidonPlugin.send;

/** One private, replaceable set of client-side markers for each viewer. */
final class BetaInspection
{
    // Exact compass bearings still have tiny sine/cosine residuals.
    private static final double EPSILON = 1.0e-10;
    private final PoseidonPlugin plugin;
    private final LegacyClaims claims;
    private final BetaSettings settings;
    private final Map<Player, Runnable> previews = new IdentityHashMap<>();
    private final Map<Player, Long> lastError = new IdentityHashMap<>();
    // Display only. Never use these remembered names for grants or identity resolution.
    private final Map<UUID, String> names = new HashMap<>();

    BetaInspection(PoseidonPlugin plugin, LegacyClaims claims, BetaSettings settings)
    {
        this.plugin = plugin;
        this.claims = claims;
        this.settings = settings;
    }

    void remember(UUID id, String name)
    {
        names.put(id, name);
    }

    void quit(Player player)
    {
        previews.remove(player);
        lastError.remove(player);
    }

    void close()
    {
        for (Runnable restore : previews.values()) restore.run();
        previews.clear();
        lastError.clear();
        names.clear();
    }

    private String text(MessageKey key, Object... args)
    {
        return settings.message(key.key(), key.defaultValue(), args);
    }

    private String owner(ClaimSnapshot claim)
    {
        UUID id = claims.ownerOf(claim);
        if (id == null) return text(MessageKey.OWNER_NAME_FOR_ADMIN_CLAIMS);
        String name = names.get(id);
        return name != null ? name : settings.message("UnknownPlayerName", "someone");
    }

    void denied(Player player, Location at, MessageKey reason)
    {
        ClaimSnapshot claim = at(at);
        if (claim != null) error(player, text(reason, owner(claim)));
    }

    private void error(Player player, String message)
    {
        long now = System.nanoTime();
        Long previous = lastError.get(player);
        if (previous != null && now - previous < 500000000L) return;
        lastError.put(player, now);
        send(player, "§c" + message);
    }

    private ClaimSnapshot at(Location point)
    {
        return claims.at(point.getWorld().getName(), point.getBlockX(), point.getBlockY(), point.getBlockZ());
    }

    void inspect(Player player, Location target, boolean nearby)
    {
        World world = player.getWorld();
        Map<BlockPoint, LegacyMarker> points = new LinkedHashMap<>();
        if (nearby)
        {
            Location here = player.getLocation();
            List<ClaimSnapshot> area = claims.nearby(world.getName(), here.getBlockX(), here.getBlockY(),
                    here.getBlockZ(), settings.nearbyRadius);
            int height = player.getEyeLocation().getBlockY();
            for (ClaimSnapshot claim : area)
            {
                if (points.size() >= LegacyOutline.MAX_MARKERS) break;
                outline(world, claim, height, points);
            }
            send(player, "§b" + text(MessageKey.SHOW_NEARBY_CLAIMS, area.size()));
        }
        else
        {
            if (target == null) target = target(player.getEyeLocation(), settings.distance);
            ClaimSnapshot claim = target == null ? null : at(target);
            if (target == null) error(player, text(MessageKey.TOO_FAR_AWAY));
            else if (claim == null) send(player, "§b" + text(MessageKey.BLOCK_NOT_CLAIMED));
            else
            {
                send(player, "§b" + text(MessageKey.BLOCK_CLAIMED, owner(claim)));
                ClaimBounds b = claim.bounds();
                if (player.hasPermission("griefprevention.seeclaimsize"))
                    send(player, "§b  " + b.xLength() + "x" + b.zLength() + "=" + b.area());
                outline(world, claim, target.getBlockY(), points);
            }
        }
        show(player, world, points);
    }

    private static void outline(World world, ClaimSnapshot claim, int y, Map<BlockPoint, LegacyMarker> points)
    {
        LegacyOutline.show(claim, y, (point, marker) -> {
            if (points.size() >= LegacyOutline.MAX_MARKERS || !world.isChunkLoaded(point.x() >> 4, point.z() >> 4)) return;
            if (marker == LegacyMarker.CORNER) points.put(point, marker);
            else points.putIfAbsent(point, marker);
        }, (x, h, z) -> solid(world, x, h, z));
    }

    void preview(Player player, ClaimSnapshot claim, int y)
    {
        Map<BlockPoint, LegacyMarker> points = new LinkedHashMap<>();
        outline(player.getWorld(), claim, y, points);
        show(player, player.getWorld(), points);
    }

    void corner(Player player, Location at)
    {
        Map<BlockPoint, LegacyMarker> points = new LinkedHashMap<>();
        points.put(new BlockPoint(at.getBlockX(), at.getBlockY(), at.getBlockZ()), LegacyMarker.CORNER);
        show(player, at.getWorld(), points);
    }

    void clear(Player player)
    {
        Runnable restore = previews.remove(player);
        if (restore != null) restore.run();
    }

    // Walk each crossed voxel once. Bukkit's old BlockIterator can load the next chunk
    // before the caller can check its state, so test the coordinates first.
    static Location target(Location eye, int distance)
    {
        World world = eye.getWorld();
        Vector look = eye.getDirection();
        int x = eye.getBlockX(), y = eye.getBlockY(), z = eye.getBlockZ();
        double dx = look.getX(), dy = look.getY(), dz = look.getZ();
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) return null;
        double tx = boundary(eye.getX(), x, dx), ty = boundary(eye.getY(), y, dy), tz = boundary(eye.getZ(), z, dz);
        while (y >= 0 && y < 128 && world.isChunkLoaded(x >> 4, z >> 4))
        {
            switch (world.getBlockTypeIdAt(x, y, z))
            {
                // Match the pre-tag Paper tool's transparent blocks.
                case 0: case 8: case 9: case 10: case 11: case 31: case 32: case 51: case 78: break;
                default: return new Location(world, x, y, z);
            }
            double next = Math.min(tx, Math.min(ty, tz));
            if (next > distance) break;
            if (tx <= next + EPSILON) { x += dx > 0 ? 1 : -1; tx += Math.abs(1 / dx); }
            if (ty <= next + EPSILON) { y += dy > 0 ? 1 : -1; ty += Math.abs(1 / dy); }
            if (tz <= next + EPSILON) { z += dz > 0 ? 1 : -1; tz += Math.abs(1 / dz); }
        }
        return null;
    }

    private static double boundary(double eye, int block, double direction)
    {
        if (Math.abs(direction) < EPSILON) return Double.POSITIVE_INFINITY;
        return ((direction > 0 ? block + 1 : block) - eye) / direction;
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

    private void show(Player player, World world, Map<BlockPoint, LegacyMarker> points)
    {
        clear(player);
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
        plugin.getServer().getScheduler().scheduleSyncDelayedTask(plugin, () -> {
            if (previews.remove(player, restore)) restore.run();
        }, settings.visualizationTicks);
    }
}

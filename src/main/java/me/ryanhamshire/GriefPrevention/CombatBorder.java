package me.ryanhamshire.GriefPrevention;

import java.util.ArrayList;
import java.util.List;
import me.ryanhamshire.GriefPrevention.util.SchedulerUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

/** Stop combatants at the edge of a PvP-safe claim without trapping players already inside. */
final class CombatBorder implements Listener {
    private final GriefPrevention plugin;

    CombatBorder(GriefPrevention plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!(event instanceof PlayerTeleportEvent)) check(event, false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (plugin.combatBorderTeleports) check(event, true);
    }

    private void check(PlayerMoveEvent event, boolean teleport) {
        if (!plugin.combatBorderEnabled || plugin.config_pvp_combatTimeoutSeconds <= 0) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || (from.getWorld() == to.getWorld() && from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ())) return;

        Player player = event.getPlayer();
        PlayerData data = plugin.dataStore.getPlayerData(player.getUniqueId());
        if (!data.inPvpCombat() || !safe(to) || safe(from)) return;

        event.setCancelled(true);
        if (teleport || from.getWorld() != to.getWorld()) return;
        long now = System.currentTimeMillis();
        if (now < data.nextCombatBorderFeedback) return;
        data.nextCombatBorderFeedback = now + 500;

        Vector back = from.toVector().subtract(to.toVector()).setY(0);
        if (plugin.combatBorderPush > 0 && back.lengthSquared() > 0) {
            player.setVelocity(back.normalize().multiply(plugin.combatBorderPush).setY(player.getVelocity().getY()));
        }
        if (plugin.combatBorderGlass) showBarrier(player, from, to);
    }

    private boolean safe(Location location) {
        World world = location.getWorld();
        if (!plugin.pvpRulesApply(world) || !plugin.claimsEnabledForWorld(world)) return false;
        Claim claim = plugin.dataStore.getClaimAt(location, false, null);
        return claim != null && plugin.claimIsPvPSafeZone(claim);
    }

    // Draw only at contact, on the protected side. No nearby-player scans or world edits.
    @SuppressWarnings("deprecation")
    private void showBarrier(Player player, Location from, Location to) {
        World world = to.getWorld();
        if (from.distanceSquared(to) > 16) return;
        boolean x = from.getBlockX() != to.getBlockX();
        boolean vertical = !x && from.getBlockZ() == to.getBlockZ();
        Material glass = Material.getMaterial("RED_STAINED_GLASS");
        boolean legacy = glass == null;
        if (legacy) glass = Material.getMaterial("STAINED_GLASS");
        if (glass == null) return;
        List<Location> shown = new ArrayList<>();
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                Location cell = to.clone().add(x ? 0 : i, vertical ? 0 : j + 1, vertical ? j : x ? i : 0);
                if (cell.getBlockY() < GriefPrevention.getWorldMinY(world) || cell.getBlockY() >= GriefPrevention.getWorldMaxY(world)
                        || !world.isChunkLoaded(cell.getBlockX() >> 4, cell.getBlockZ() >> 4)
                        || !cell.getBlock().isEmpty() || !safe(cell)) continue;
                if (legacy) player.sendBlockChange(cell, glass, (byte) 14);
                else player.sendBlockChange(cell, glass.createBlockData());
                shown.add(cell);
            }
        }
        if (shown.isEmpty()) return;
        SchedulerUtil.runLaterEntity(plugin, player, () -> {
            if (!player.isOnline() || player.getWorld() != world) return;
            for (Location cell : shown) {
                if (!world.isChunkLoaded(cell.getBlockX() >> 4, cell.getBlockZ() >> 4)) continue;
                if (legacy) player.sendBlockChange(cell, cell.getBlock().getType(), cell.getBlock().getData());
                else player.sendBlockChange(cell, cell.getBlock().getBlockData());
            }
        }, 8L);
    }
}

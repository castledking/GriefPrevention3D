package me.ryanhamshire.GriefPrevention;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.protection.BlockPoint;
import com.griefprevention.protection.CombatBarrier;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import me.ryanhamshire.GriefPrevention.util.SchedulerUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

/** Stop combatants at the edge of a PvP-safe claim without trapping players already inside. */
final class CombatBorder implements Listener {
    private final GriefPrevention plugin;
    private final Map<UUID, Preview> previews = new ConcurrentHashMap<>();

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
        if (!data.inPvpCombat()) return;
        if (plugin.combatBorderGlass) track(player);
        if (!safe(to) || safe(from)) return;

        event.setCancelled(true);
        if (teleport || from.getWorld() != to.getWorld()) return;
        long now = System.currentTimeMillis();
        if (now < data.nextCombatBorderFeedback) return;
        data.nextCombatBorderFeedback = now + 500;

        Vector back = from.toVector().subtract(to.toVector()).setY(0);
        if (plugin.combatBorderPush > 0 && back.lengthSquared() > 0) {
            // Paper resets velocity while correcting cancelled moves. Apply the push
            // on the player's next tick, unless they have already left the edge.
            Location edge = from.clone();
            SchedulerUtil.runLaterEntity(plugin, player, () -> {
                if (!player.isOnline() || player.isDead() || !plugin.combatBorderEnabled
                        || plugin.combatBorderPush <= 0 || !data.inPvpCombat()) return;
                Location current = player.getLocation();
                if (current.getWorld() != edge.getWorld() || current.distanceSquared(edge) > 4) return;
                player.setVelocity(back.normalize().multiply(plugin.combatBorderPush).setY(player.getVelocity().getY()));
            }, 1L);
        }
    }

    private boolean safe(Location location) {
        World world = location.getWorld();
        if (!plugin.pvpRulesApply(world) || !plugin.claimsEnabledForWorld(world)) return false;
        Claim claim = plugin.dataStore.getClaimAt(location, false, null);
        return claim != null && plugin.claimIsPvPSafeZone(claim);
    }

    // Start on a successful PvP hit, even if the player stays still. Movement can
    // also start a preview after a config reload or a tag supplied by an addon.
    void track(Player player) {
        if (plugin.config_pvp_combatTimeoutSeconds <= 0) return;
        UUID id = player.getUniqueId();
        if (previews.containsKey(id)) return;
        Preview preview = new Preview(player);
        if (preview.glass != null && previews.putIfAbsent(id, preview) == null) {
            SchedulerUtil.runLaterEntity(plugin, player, preview, 1L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        previews.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Preview preview = previews.get(event.getPlayer().getUniqueId());
        if (preview != null) preview.barrier.forget();
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Preview preview = previews.remove(event.getEntity().getUniqueId());
        if (preview != null) preview.clear();
    }

    void close() {
        for (Preview preview : previews.values()) preview.clear();
        previews.clear();
    }

    private final class Preview implements Runnable, CombatBarrier.View {
        private final Player player;
        private final CombatBarrier barrier = new CombatBarrier();
        private final Material glass;
        private final boolean legacy;
        private World world;
        private int minY;
        private int maxY;

        Preview(Player player) {
            this.player = player;
            Material red = Material.getMaterial("RED_STAINED_GLASS");
            legacy = red == null;
            glass = legacy ? Material.getMaterial("STAINED_GLASS") : red;
        }

        @Override
        public void run() {
            UUID id = player.getUniqueId();
            if (previews.get(id) != this) return;
            if (!player.isOnline() || player.isDead() || !plugin.combatBorderEnabled || !plugin.combatBorderGlass
                    || plugin.config_pvp_combatTimeoutSeconds <= 0 || !plugin.dataStore.getPlayerData(id).inPvpCombat()) {
                previews.remove(id, this);
                clear();
                return;
            }

            Location at = player.getLocation();
            if (world != at.getWorld()) {
                barrier.forget();
                world = at.getWorld();
                minY = GriefPrevention.getWorldMinY(world);
                maxY = GriefPrevention.getWorldMaxY(world);
            }
            if (plugin.pvpRulesApply(world) && plugin.claimsEnabledForWorld(world)) {
                ClaimBounds area = CombatBarrier.area(at.getBlockX(), at.getBlockY(), at.getBlockZ(), plugin.combatBorderRadius);
                Location probe = new Location(world, 0, 0, 0);
                barrier.update(area, plugin.dataStore.nearbyClaimSnapshots(world, area), (x, y, z) -> {
                    probe.setX(x);
                    probe.setY(y);
                    probe.setZ(z);
                    Claim claim = plugin.dataStore.getClaimAt(probe, false, null);
                    return claim != null && plugin.claimIsPvPSafeZone(claim);
                }, this);
            } else {
                barrier.clear(this);
            }
            SchedulerUtil.runLaterEntity(plugin, player, this, CombatBarrier.UPDATE_TICKS);
        }

        void clear() {
            if (player.isOnline() && player.getWorld() == world) barrier.clear(this);
            else barrier.forget();
        }

        private boolean loaded(BlockPoint point) {
            int cx = point.x() >> 4;
            int cz = point.z() >> 4;
            return point.y() >= minY && point.y() < maxY && CompatUtil.ownsChunk(world, cx, cz)
                    && world.isChunkLoaded(cx, cz);
        }

        @Override
        public boolean isAir(BlockPoint point) {
            return loaded(point) && world.getBlockAt(point.x(), point.y(), point.z()).isEmpty();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void show(BlockPoint point) {
            Location cell = new Location(world, point.x(), point.y(), point.z());
            if (legacy) player.sendBlockChange(cell, glass, (byte) 14);
            else player.sendBlockChange(cell, glass.createBlockData());
        }

        @Override
        @SuppressWarnings("deprecation")
        public void restore(BlockPoint point) {
            if (!loaded(point)) return;
            Block block = world.getBlockAt(point.x(), point.y(), point.z());
            Location cell = new Location(world, point.x(), point.y(), point.z());
            if (legacy) player.sendBlockChange(cell, block.getType(), block.getData());
            else player.sendBlockChange(cell, block.getBlockData());
        }
    }
}

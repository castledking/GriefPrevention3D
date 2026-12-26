package me.ryanhamshire.GriefPrevention;

import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.PigZapEvent;

/** A single Bukkit 1.7.10 bolt can reach blocks and pigs on both sides of a claim. */
final class LegacyLightningHandler implements Listener {
    private final GriefPrevention plugin;

    LegacyLightningHandler(GriefPrevention plugin) {
        this.plugin = plugin;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onPigZap(PigZapEvent event) {
        // Replacement bypasses the creature damage event.
        if (plugin.config_claims_protectCreatures && claimed(event.getEntity().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onLightningIgnite(BlockIgniteEvent event) {
        // BlockEventHandler already checks the bolt. Check the random fire offset too.
        if (event.getCause() == BlockIgniteEvent.IgniteCause.LIGHTNING && claimed(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    private boolean claimed(Location location) {
        return plugin.claimsEnabledForWorld(location.getWorld())
                && plugin.dataStore.getClaimAt(location, false, null) != null;
    }
}

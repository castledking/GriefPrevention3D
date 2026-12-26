package me.ryanhamshire.GriefPrevention;

import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PigZapEvent;

/** Bukkit 1.7.10 replaces the pig without going through the creature damage event. */
final class LegacyPigZapHandler implements Listener {
    private final GriefPrevention plugin;

    LegacyPigZapHandler(GriefPrevention plugin) {
        this.plugin = plugin;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOWEST)
    public void onPigZap(PigZapEvent event) {
        if (!plugin.config_claims_protectCreatures) return;
        // A single bolt can reach pigs on both sides of a claim boundary.
        Location location = event.getEntity().getLocation();
        if (plugin.claimsEnabledForWorld(location.getWorld())
                && plugin.dataStore.getClaimAt(location, false, null) != null) {
            event.setCancelled(true);
        }
    }
}

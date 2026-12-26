package me.ryanhamshire.GriefPrevention;

import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;

/**
 * Keeps the public PlayerEventHandler callback available to existing addons while allowing
 * 1.7 to enumerate its declared methods without resolving this 1.8-only event.
 */
public interface ArmorStandInteraction {
    void onPlayerInteractEntity(PlayerInteractEntityEvent event);

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    default void onPlayerInteractAtEntity(PlayerInteractAtEntityEvent event) {
        // A direct upcast forces Java 8 to resolve the absent subclass when verifying this
        // interface on 1.7. Defer the type check to invocation on 1.8+ instead.
        PlayerInteractEntityEvent interaction = (PlayerInteractEntityEvent) (Object) event;
        if (interaction.getRightClicked().getType() == EntityType.ARMOR_STAND) {
            onPlayerInteractEntity(interaction);
        }
    }
}

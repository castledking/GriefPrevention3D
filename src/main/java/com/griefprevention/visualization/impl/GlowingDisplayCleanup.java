package com.griefprevention.visualization.impl;

import java.util.Set;
import java.util.regex.Pattern;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;

/** Discard markers saved by older GP3D builds as their chunks load. */
public final class GlowingDisplayCleanup implements Listener {
    static final String BASE = "gp_vis";
    static final String SUBDIV = "gp_vis_subdiv";
    static final String OUTLINE = "gp_vis_outline";
    private static final Pattern VIEWER = Pattern.compile(
            BASE + "_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (!(entity instanceof BlockDisplay) || !entity.isPersistent()) continue;
            Set<String> tags = entity.getScoreboardTags();
            if (!tags.contains(BASE) || !(tags.contains(SUBDIV) || tags.contains(OUTLINE))) continue;
            for (String tag : tags) {
                if (VIEWER.matcher(tag).matches()) {
                    entity.remove();
                    break;
                }
            }
        }
    }
}

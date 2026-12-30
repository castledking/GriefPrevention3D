package com.griefprevention.visualization.impl;

import com.griefprevention.util.IntVector;
import com.griefprevention.visualization.VisualizationType;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import me.ryanhamshire.GriefPrevention.util.SchedulerUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class GlowingVisualization extends FakeBlockVisualization {

    // Each application has its own position map. A null entry reserves a pending spawn.
    // Detaching the map invalidates all of that application's queued callbacks at once.
    private final Map<UUID, Map<IntVector, BlockDisplay>> tracks = new HashMap<>();
    private final Map<IntVector, BlockData> displayLocations = new HashMap<>();
    // Optional per-position glow color overrides (e.g., ADMIN_CLAIM glowstone corners -> orange)
    private final Map<IntVector, org.bukkit.Color> glowColorOverrides = new HashMap<>();
    private final GriefPrevention plugin;
    private static final float OUTLINE_SCALE = 1.005f;
    private static final AxisAngle4f ROT_IDENTITY = new AxisAngle4f(0f, 0f, 1f, 0f); // angle=0 means identity

    /** Get default glow color for a block material */
    private static org.bukkit.Color defaultGlowColor(Material m) {
        switch (m) {
            case GOLD_BLOCK:
            case GLOWSTONE:
                return org.bukkit.Color.YELLOW;
            case IRON_BLOCK:
            case WHITE_WOOL:
                return org.bukkit.Color.WHITE;
            case DIAMOND_BLOCK:
                return org.bukkit.Color.AQUA;
            case REDSTONE_ORE:
            case NETHERRACK:
                return org.bukkit.Color.RED;
            case PUMPKIN:
                return org.bukkit.Color.ORANGE;
            case LIME_GLAZED_TERRACOTTA:
            case LIME_WOOL:
            case EMERALD_BLOCK:
                return org.bukkit.Color.LIME;
            default:
                return org.bukkit.Color.YELLOW;
        }
    }

    @Override
    protected boolean canReuse(@NotNull Player player) {
        if (!super.canReuse(player)) return false;
        // Unloading a chunk discards its temporary displays even if the viewer
        // returns to the same position before the one-minute timer expires.
        synchronized (tracks) {
            Map<IntVector, BlockDisplay> track = tracks.get(player.getUniqueId());
            if (track == null || track.isEmpty()) return false;
            for (Map.Entry<IntVector, BlockDisplay> marker : track.entrySet()) {
                BlockDisplay display = marker.getValue();
                if (display == null || !canReadMarker(marker.getKey()) || !display.isValid()) return false;
            }
            return true;
        }
    }

    private void releaseDisplays(@Nullable Player player) {
        Collection<Map<IntVector, BlockDisplay>> detached;
        synchronized (tracks) {
            if (player == null) {
                // Bukkit may already have dropped the viewer during disconnect.
                detached = new ArrayList<>(tracks.values());
                tracks.clear();
            } else {
                Map<IntVector, BlockDisplay> track = tracks.remove(player.getUniqueId());
                if (track == null) return;
                detached = Collections.singleton(track);
            }
        }
        for (Map<IntVector, BlockDisplay> track : detached) {
            track.forEach(this::removeDisplay);
        }
    }

    private void removeDisplay(IntVector pos, @Nullable BlockDisplay display) {
        if (display == null) return;
        // A teleport can leave the marker in another Folia region. Never read
        // its location or validity from the viewer's new region.
        if (CompatUtil.ownsChunk(world, pos.x() >> 4, pos.z() >> 4)) {
            if (display.isValid()) display.remove();
        } else {
            SchedulerUtil.runLaterEntity(plugin, display, display::remove, 1L);
        }
    }

    public GlowingVisualization(@NotNull World world, @NotNull IntVector visualizeFrom, int height) {
        super(world, visualizeFrom, height);
        this.plugin = GriefPrevention.instance;
    }

    @Override
    public void handleBlockBreak(@NotNull Player player, @NotNull Block block) {
        if (!world.equals(block.getWorld())) return;
        IntVector pos = new IntVector(block);
        BlockDisplay display;
        synchronized (tracks) {
            Map<IntVector, BlockDisplay> track = tracks.get(player.getUniqueId());
            display = track == null ? null : track.remove(pos);
        }
        removeDisplay(pos, display);

        int bx = block.getX();
        int by = block.getY();
        int bz = block.getZ();
        synchronized (this) {
            Set<IntVector> removed = new HashSet<>();
            displayLocations.entrySet().removeIf(e -> {
                IntVector v = e.getKey();
                if (v.x() != bx || v.z() != bz) return false;
                Material m = e.getValue().getMaterial();
                boolean isSubdiv = (m == Material.WHITE_WOOL || m == Material.IRON_BLOCK);
                boolean shouldRemove = isSubdiv ? (v.y() == by) : true;
                if (shouldRemove) removed.add(v);
                return shouldRemove;
            });
            glowColorOverrides.keySet().removeIf(removed::contains);
        }

        removeElementAt(player, pos);
    }

    @Override
    protected void apply(@NotNull Player player, @NotNull PlayerData playerData) {
        releaseDisplays(player);
        synchronized (this) {
            displayLocations.clear();
            glowColorOverrides.clear();
        }

        // Call super.apply() to show the underlying FakeBlockVisualization (yellow outline blocks)
        super.apply(player, playerData);

        // Immediately create displays for better responsiveness and to prevent duplicates
        createDisplaysForPlayer(player);
    }

    /**
     * Immediately create displays for a player to avoid timing issues with multiple visualization calls
     */
    private void createDisplaysForPlayer(@NotNull Player player) {
        if (!player.isOnline()) return;

        // Create a copy of the current display locations (populated by draw())
        Map<IntVector, BlockData> locationsToDisplay;
        synchronized (this) {
            locationsToDisplay = new HashMap<>(displayLocations);
        }

        UUID playerId = player.getUniqueId();
        Map<IntVector, BlockDisplay> track = new HashMap<>();
        synchronized (tracks) {
            tracks.put(playerId, track);
        }

        try {
            // Create displays for each location
            for (Map.Entry<IntVector, BlockData> entry : locationsToDisplay.entrySet()) {
                IntVector pos = entry.getKey();
                if (pos != null && canReadMarker(pos)) {
                    createBlockDisplay(player, pos, entry.getValue(), track);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error creating block displays: " +
                (e.getMessage() != null ? e.getMessage() : "Unknown error (message was null)"));
            if (e.getCause() != null) {
                plugin.getLogger().warning("Cause: " + e.getCause().getMessage());
                e.getCause().printStackTrace();
            } else {
                plugin.getLogger().warning("No cause available");
                e.printStackTrace();
            }
        }
    }

    @Override
    public void revert(@Nullable Player player) {
        try {
            super.revert(player);
        } finally {
            releaseDisplays(player);
            synchronized (this) {
                displayLocations.clear();
                glowColorOverrides.clear();
            }
        }
    }

    @Override
    protected void onElementAdded(@NotNull IntVector location, @NotNull BlockData fakeData, @NotNull VisualizationType type) {
        synchronized (this) {
            // Track ALL fake block locations for glow display creation, not just the ones we create manually
            displayLocations.put(location, fakeData);

            // Apply glow color overrides for specific types
            if ((type == VisualizationType.ADMIN_CLAIM || type == VisualizationType.ADMIN_CLAIM_3D)
                    && fakeData.getMaterial() == Material.GLOWSTONE) {
                glowColorOverrides.put(location, org.bukkit.Color.ORANGE);
            }
            // Red glow for conflict zones
            if (type == VisualizationType.CONFLICT_ZONE || type == VisualizationType.CONFLICT_ZONE_3D) {
                glowColorOverrides.put(location, org.bukkit.Color.RED);
            }
        }
    }
    
    private static void prepareDisplay(BlockDisplay display) {
        // A viewer can unload the chunk before expiry. Never save a preview in the world.
        display.setPersistent(false);
        display.setVisibleByDefault(false);
    }

    private void createBlockDisplay(Player player, IntVector pos, BlockData blockData,
                                    Map<IntVector, BlockDisplay> track) {
        if (blockData == null || !player.isOnline()) return;
        
        // For 3D and admin claims, use exact coordinates without terrain snapping
        Material mat = blockData.getMaterial();
        boolean isExactPlacement = mat == Material.WHITE_WOOL || mat == Material.IRON_BLOCK ||
                                   mat == Material.REDSTONE_ORE || mat == Material.NETHERRACK ||
                                   mat == Material.GLOWSTONE || mat == Material.PUMPKIN ||
                                   mat == Material.DIAMOND_BLOCK;

        int y;
        if (isExactPlacement) {
            y = pos.y();
        } else {
            Block visibleLocation = getVisibleLocation(pos);
            y = visibleLocation.getY();
        }

        // Ensure Y is within world bounds
        y = Math.max(GriefPrevention.getWorldMinY(world), Math.min(GriefPrevention.getWorldMaxY(world), y));
        
        IntVector markerPos = new IntVector(pos.x(), y, pos.z());
        UUID playerId = player.getUniqueId();
        synchronized (tracks) {
            if (tracks.get(playerId) != track || track.containsKey(markerPos)) return;
            track.put(markerPos, null);
        }

        Location loc = markerPos.toLocation(world);
        SchedulerUtil.runLaterEntity(plugin, player, () -> {
            synchronized (tracks) {
                if (tracks.get(playerId) != track || !track.containsKey(markerPos)) return;
            }
            if (!player.isOnline() || player.getWorld() != world || !canReadMarker(markerPos)) return;

            BlockDisplay display = null;
            try {
                // Hide before the entity tracker sees it. A spawn followed by hiding sends a
                // transient display to nearby players and two spawns to the intended viewer.
                try {
                    display = world.spawn(loc, BlockDisplay.class, GlowingVisualization::prepareDisplay);
                } catch (NoSuchMethodError legacyConsumer) {
                    // Early 1.19.4 servers have Bukkit's Consumer instead of java.util.function.Consumer.
                    display = world.spawn(loc, BlockDisplay.class);
                    prepareDisplay(display);
                }

                display.addScoreboardTag(GlowingDisplayCleanup.BASE);
                display.addScoreboardTag(GlowingDisplayCleanup.BASE + "_" + playerId);
                display.addScoreboardTag(isExactPlacement ? GlowingDisplayCleanup.SUBDIV : GlowingDisplayCleanup.OUTLINE);

                display.setBlock(blockData);
                display.setGlowing(true);
                display.setBrightness(new Display.Brightness(12, 12));
                display.setShadowStrength(0.0f);
                display.setShadowRadius(0.0f);

                // Apply transformation: scale slightly larger and offset to stay centered
                // offset = -(scale - 1) / 2 recenters the scaled block on the original corner
                float s = OUTLINE_SCALE;
                float o = -(s - 1.0f) / 2.0f;
                display.setTransformation(new Transformation(
                        new Vector3f(o, o, o),  // translation (recenter for scale)
                        ROT_IDENTITY,           // left rotation (identity)
                        new Vector3f(s, s, s),  // scale
                        ROT_IDENTITY            // right rotation (identity)
                ));

                display.setViewRange(96);
                display.setInterpolationDuration(0);  // No lerp slide on spawn

                // Apply glow color override (use pos directly as key - IntVector is immutable)
                org.bukkit.Color override;
                synchronized (GlowingVisualization.this) {
                    override = glowColorOverrides.get(pos);
                }
                display.setGlowColorOverride(override != null ? override : defaultGlowColor(blockData.getMaterial()));

                if (!display.isValid()) return;
                player.showEntity(plugin, display);
                synchronized (tracks) {
                    if (tracks.get(playerId) == track && track.containsKey(markerPos)) {
                        track.put(markerPos, display);
                        return;
                    }
                }
                // The view was cleared, or the block was broken, during the spawn event.
                display.remove();
            } catch (Exception e) {
                if (display != null) display.remove();
                plugin.getLogger().warning("Error creating block display at " + loc + ": " + e.getMessage());
                if (e.getCause() != null) {
                    e.getCause().printStackTrace();
                }
            }
        }, 1L);
    }
}

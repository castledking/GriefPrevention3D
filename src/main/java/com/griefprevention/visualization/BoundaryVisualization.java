package com.griefprevention.visualization;

import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.CustomLogEntryTypes;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import com.griefprevention.events.BoundaryVisualizationEvent;
import com.griefprevention.util.IntVector;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import me.ryanhamshire.GriefPrevention.util.SchedulerUtil;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.stream.Collectors;
import java.util.Collections;

/**
 * A representation of a system for displaying rectangular {@link Boundary Boundaries} to {@link Player Players}.
 * This is used to display claim areas, conflicting claims, and more.
 */
public abstract class BoundaryVisualization
{

    private final Collection<Boundary> elements = new HashSet<>();
    protected final @NotNull World world;
    protected final @NotNull IntVector visualizeFrom;
    protected final int height;
    // A glow-only renderer swap shares the original timeout, including for temporary previews.
    private @Nullable Object expiry;

    /**
     * Construct a new {@code BoundaryVisualization}.
     *
     * @param world the {@link World} being visualized in
     * @param visualizeFrom the {@link IntVector} representing the world coordinate being visualized from
     * @param height the height of the visualization
     */
    protected BoundaryVisualization(@NotNull World world, @NotNull IntVector visualizeFrom, int height)
    {
        this.world = world;
        this.visualizeFrom = visualizeFrom;
        this.height = height;
    }

    /**
     * Check if a {@link Player} can visualize the {@code BoundaryVisualization}.
     *
     * @param player the visualization target
     * @return true if able to visualize
     */
    @Contract("null -> false")
    protected boolean canVisualize(@Nullable Player player) {
        return player != null && player.isOnline() && !elements.isEmpty() && Objects.equals(world, player.getWorld());
    }

    /** Whether an identical inspection can keep the previous rendering. */
    protected boolean canReuse(@NotNull Player player) {
        return canVisualize(player);
    }

    /**
     * Apply the {@code BoundaryVisualization} to a {@link Player}.
     *
     * @param player the visualization target
     * @param playerData the {@link PlayerData} of the visualization target
     */
    protected void apply(@NotNull Player player, @NotNull PlayerData playerData)
    {
        // Remember the visualization so it can be reverted.
        playerData.setVisibleBoundaries(this);

        // Apply all visualization elements.
        elements.forEach(element -> draw(player, element));

        // Schedule automatic reversion.
        scheduleRevert(player, playerData);
    }

    /**
     * Draw a {@link Boundary} in the visualization for a {@link Player}.
     *
     * @param player the visualization target
     * @param boundary the {@code Boundary} to draw
     */
    protected abstract void draw(@NotNull Player player, @NotNull Boundary boundary);

    /**
     * Schedule automatic reversion of the visualization.
     *
     * <p>Some implementations may automatically revert without additional help and may wish to override this method to
     * prevent extra task scheduling.</p>
     *
     * @param player the visualization target
     * @param playerData the {@link PlayerData} of the visualization target
     */
    protected void scheduleRevert(@NotNull Player player, @NotNull PlayerData playerData)
    {
        if (expiry != null) return;
        Object token = new Object();
        expiry = token;
        SchedulerUtil.runLaterEntity(
                GriefPrevention.instance,
                player,
                () -> {
                    BoundaryVisualization current = playerData.getVisibleBoundaries();
                    if (current != null && current.expiry == token) playerData.setVisibleBoundaries(null);
                },
                20L * 60);
    }

    /**
     * Revert the visualization for a {@link Player}.
     *
     * @param player the visualization target
     */
    public void revert(@Nullable Player player)
    {
        // If the player cannot visualize the blocks, they should already be effectively reverted.
        if (!canVisualize(player))
        {
            return;
        }

        // Revert data as necessary for any sent elements.
        elements.forEach(element -> erase(player, element));
    }

    /**
     * Erase a {@link Boundary} in the visualization for a {@link Player}.
     *
     * @param player the visualization target
     * @param boundary the {@code Boundary} to erase
     */
    protected abstract void erase(@NotNull Player player, @NotNull Boundary boundary);

    /**
     * Optional hook: React to a block broken by the viewing player. Implementations can
     * remove just the element(s) at that location for a smoother UX where visuals
     * disappear as the player breaks the highlighted blocks.
     * Default is no-op.
     *
     * @param player the player breaking the block
     * @param block the broken block
     */
    public void handleBlockBreak(@NotNull Player player, @NotNull org.bukkit.block.Block block) {
        // no-op by default; subclasses may override
    }

    /**
     * Helper method for quickly visualizing an area.
     *
     * @param player the {@link Player} visualizing the area
     * @param boundingBox the {@link BoundingBox} being visualized
     * @param type the {@link VisualizationType type of visualization}
     */
    public static void visualizeArea(
            @NotNull Player player,
            @NotNull BoundingBox boundingBox,
            @NotNull VisualizationType type) {
        visualizeArea(player, boundingBox, type, player.getEyeLocation().getBlockY());
    }

    /**
     * Helper method for quickly visualizing an area with a custom style.
     *
     * @param player the {@link Player} visualizing the area
     * @param boundingBox the {@link BoundingBox} being visualized
     * @param style the {@link VisualizationStyle style of visualization}
     */
    public static void visualizeArea(
            @NotNull Player player,
            @NotNull BoundingBox boundingBox,
            @NotNull VisualizationStyle style) {
        visualizeArea(player, boundingBox, style, player.getEyeLocation().getBlockY());
    }

    /**
     * Helper method for quickly visualizing an area at a specific Y height.
     *
     * @param player the {@link Player} visualizing the area
     * @param boundingBox the {@link BoundingBox} being visualized
     * @param type the {@link VisualizationType type of visualization}
     * @param height the Y height at which to render the visualization
     */
    public static void visualizeArea(
            @NotNull Player player,
            @NotNull BoundingBox boundingBox,
            @NotNull VisualizationType type,
            int height) {
        visualizeArea(player, boundingBox, (VisualizationStyle) type, height);
    }

    /**
     * Helper method for quickly visualizing an area at a specific Y height with a custom style.
     *
     * @param player the {@link Player} visualizing the area
     * @param boundingBox the {@link BoundingBox} being visualized
     * @param style the {@link VisualizationStyle style of visualization}
     * @param height the Y height at which to render the visualization
     */
    public static void visualizeArea(
            @NotNull Player player,
            @NotNull BoundingBox boundingBox,
            @NotNull VisualizationStyle style,
            int height) {
        @SuppressWarnings("null")
        Set<Boundary> boundaries = Collections.singleton(new Boundary(boundingBox, style));
        BoundaryVisualizationEvent event = new BoundaryVisualizationEvent(player,
                boundaries,
                height);
        callAndVisualize(event);
    }

    /**
     * Helper method for quickly visualizing a claim and all its children.
     *
     * @param player the {@link Player} visualizing the area
     * @param claim the {@link Claim} being visualized
     * @param type the {@link VisualizationType type of visualization}
     */
    public static void visualizeClaim(
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull VisualizationType type)
    {
        visualizeClaim(player, claim, type, player.getEyeLocation().getBlockY());
    }

    /**
     * Helper method for quickly visualizing a claim with a custom style.
     *
     * @param player the {@link Player} visualizing the area
     * @param claim the {@link Claim} being visualized
     * @param style the {@link VisualizationStyle style of visualization}
     */
    public static void visualizeClaim(
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull VisualizationStyle style)
    {
        visualizeClaim(player, claim, style, player.getEyeLocation().getBlockY());
    }

    /**
     * Helper method for quickly visualizing a claim and all its children.
     *
     * @param player the {@link Player} visualizing the area
     * @param claim the {@link Claim} being visualized
     * @param type the {@link VisualizationType type of visualization}
     * @param block the {@link Block} on which the visualization was initiated
     */
    public static void visualizeClaim(
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull VisualizationType type,
            @NotNull Block block)
    {
        visualizeClaim(player, claim, type, block.getY());
    }

    /**
     * Helper method for quickly visualizing a claim and all its children with a custom style.
     *
     * @param player the {@link Player} visualizing the area
     * @param claim the {@link Claim} being visualized
     * @param style the {@link VisualizationStyle style of visualization}
     * @param block the {@link Block} on which the visualization was initiated
     */
    public static void visualizeClaim(
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull VisualizationStyle style,
            @NotNull Block block)
    {
        visualizeClaim(player, claim, style, block.getY());
    }

    /**
     * Helper method for quickly visualizing a claim and all its children.
     *
     * @param player the {@link Player} visualizing the area
     * @param claim the {@link Claim} being visualized
     * @param type the {@link VisualizationType}
     * @param height the height at which the visualization was initiated
     */
    private static void visualizeClaim(
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull VisualizationType type,
            int height)
    {
        visualizeClaim(player, claim, (VisualizationStyle) type, height);
    }

    /**
     * Helper method for quickly visualizing a claim and all its children with a custom style.
     *
     * @param player the {@link Player} visualizing the area
     * @param claim the {@link Claim} being visualized
     * @param style the {@link VisualizationStyle}
     * @param height the height at which the visualization was initiated
     */
    private static void visualizeClaim(
            @NotNull Player player,
            @NotNull Claim claim,
            @NotNull VisualizationStyle style,
            int height)
    {
        BoundaryVisualizationEvent event = new BoundaryVisualizationEvent(player, defineBoundaries(claim, style), height);
        callAndVisualize(event);
    }

    /**
     * Define {@link Boundary Boundaries} for a claim and its children.
     *
     * @param claim the {@link Claim}
     * @param type the {@link VisualizationType}
     * @return the resulting {@code Boundary} values
     */
    private static Collection<Boundary> defineBoundaries(Claim claim, VisualizationType type)
    {
        if (claim == null) return Collections.emptySet();

        // Special visualizations focus exclusively on the supplied claim.
        if (type == VisualizationType.CONFLICT_ZONE || type == VisualizationType.CONFLICT_ZONE_3D || type == VisualizationType.INITIALIZE_ZONE || type == VisualizationType.INITIALIZE_ZONE_3D)
        {
            @SuppressWarnings("null")
            Set<Boundary> boundary = Collections.singleton(new Boundary(claim, type));
            return boundary;
        }

        // When targeting a 3D claim, visualize it (and its descendants) without promoting to the parent so inner 3D
        // subdivisions render correctly.
        if (claim.is3D())
        {
            Set<Boundary> boundaries = new HashSet<>();
            // Use ADMIN_CLAIM_3D only for top-level admin claims.
            // Subdivisions of admin claims have null owner (isAdminClaim == true) but should use
            // SUBDIVISION_3D so they render with white/iron instead of pumpkin/glowstone.
            VisualizationType claimType = claim.isAdminClaim() && claim.parent == null
                    ? VisualizationType.ADMIN_CLAIM_3D
                    : VisualizationType.SUBDIVISION_3D;
            addClaimWithDescendants(boundaries, claim, claimType);
            return boundaries;
        }

        // For non-3D claims, promote to the highest non-3D ancestor so all subdivisions are rendered together.
        Claim root = claim;
        while (root.parent != null && !root.parent.is3D())
        {
            root = root.parent;
        }

        VisualizationType rootType;
        if (root == claim)
        {
            rootType = type;
            if (rootType == VisualizationType.CLAIM && root.isAdminClaim())
            {
                rootType = VisualizationType.ADMIN_CLAIM;
            }
        }
        else
        {
            rootType = root.isAdminClaim() ? VisualizationType.ADMIN_CLAIM : VisualizationType.CLAIM;
        }

        Set<Boundary> boundaries = new HashSet<>();
        addClaimWithDescendants(boundaries, root, rootType);
        return boundaries;
    }

    private static Collection<Boundary> defineBoundaries(Claim claim, VisualizationStyle style)
    {
        if (style instanceof VisualizationType)
        {
            return defineBoundaries(claim, (VisualizationType) style);
        }
        if (claim == null) return Collections.emptySet();

        Set<Boundary> boundaries = new HashSet<>();
        addClaimWithDescendants(boundaries, claim, style);
        return boundaries;
    }

    private static void addClaimWithDescendants(Set<Boundary> boundaries, Claim claim, VisualizationType type)
    {
        boundaries.add(new Boundary(claim, type));

        for (Claim child : claim.children)
        {
            if (!child.inDataStore) continue;

            VisualizationType childType = child.is3D()
                    ? VisualizationType.SUBDIVISION_3D
                    : VisualizationType.SUBDIVISION;

            addClaimWithDescendants(boundaries, child, childType);
        }
    }

    private static void addClaimWithDescendants(Set<Boundary> boundaries, Claim claim, VisualizationStyle style)
    {
        boundaries.add(new Boundary(claim, style));

        for (Claim child : claim.children)
        {
            if (!child.inDataStore) continue;

            addClaimWithDescendants(boundaries, child, style);
        }
    }

    /**
     * Helper method for quickly visualizing a collection of nearby claims.
     *
     * @param player the {@link Player} visualizing the area
     * @param claims the {@link Claim Claims} being visualized
     * @param height the height at which the visualization was initiated
     */
    private static final int VERTICAL_RANGE = 16;

    public static void visualizeNearbyClaims(
            @NotNull Player player,
            @NotNull Collection<Claim> claims,
            int height)
    {
        int playerY = player.getLocation().getBlockY();
        @SuppressWarnings("null")
        Set<Boundary> boundaries = claims.stream()
                        .filter(claim -> !claim.is3D() || withinVerticalRange(claim, playerY))
                        .map(claim -> new Boundary(
                                claim,
                                claim.isAdminClaim() && claim.parent == null
                                        ? (claim.is3D() ? VisualizationType.ADMIN_CLAIM_3D : VisualizationType.ADMIN_CLAIM)
                                        : claim.is3D() ? VisualizationType.SUBDIVISION_3D : VisualizationType.CLAIM))
                        .collect(Collectors.toSet());
        BoundaryVisualizationEvent event = new BoundaryVisualizationEvent(
                player,
                boundaries,
                height);
        callAndVisualize(event);
    }

    private static boolean withinVerticalRange(@NotNull Claim claim, int playerY) {
        int claimMinY = claim.getLesserBoundaryCorner().getBlockY();
        int claimMaxY = claim.getGreaterBoundaryCorner().getBlockY();
        if (claimMinY > claimMaxY) {
            int temp = claimMinY;
            claimMinY = claimMaxY;
            claimMaxY = temp;
        }
        return claimMinY <= playerY + VERTICAL_RANGE && claimMaxY >= playerY - VERTICAL_RANGE;
    }

    /**
     * Add nearby claim boundaries to the player's existing visualization without clearing it.
     * This preserves shaped claim edit state (draft points, segments, etc.) while adding
     * nearby claim borders. If the player has an active shaped edit visualization,
     * the nearby claim boundaries are merged in and the combined set is re-visualized.
     */
    public static void mergeNearbyClaims(@NotNull Player player, @NotNull Collection<Claim> claims) {
        int playerY = player.getLocation().getBlockY();
        PlayerData playerData = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
        BoundaryVisualization currentVisualization = playerData.getVisibleBoundaries();

        Set<Boundary> nearbyBoundaries = claims.stream()
                .filter(claim -> !claim.is3D() || withinVerticalRange(claim, playerY))
                .map(claim -> new Boundary(
                        claim,
                        claim.isAdminClaim() && claim.parent == null
                                ? (claim.is3D() ? VisualizationType.ADMIN_CLAIM_3D : VisualizationType.ADMIN_CLAIM)
                                : claim.is3D() ? VisualizationType.SUBDIVISION_3D : VisualizationType.CLAIM))
                .collect(Collectors.toSet());

        if (nearbyBoundaries.isEmpty()) {
            return;
        }

        // If there's an existing visualization, merge nearby boundaries into it
        // and re-apply the combined set so both shaped edit state and nearby claims are visible
        if (currentVisualization != null && !currentVisualization.elements.isEmpty()) {
            // Start with existing elements (shaped edit state) and add nearby claim boundaries
            Set<Boundary> combined = new HashSet<>(currentVisualization.elements);
            combined.addAll(nearbyBoundaries);

            // Clear old visualization and apply combined set
            playerData.setVisibleBoundaries(null);

            BoundaryVisualizationEvent event = new BoundaryVisualizationEvent(
                    player, combined, player.getEyeLocation().getBlockY());
            callAndVisualize(event);
        } else {
            // No existing visualization, create a new one with just nearby claims
            BoundaryVisualizationEvent event = new BoundaryVisualizationEvent(
                    player, nearbyBoundaries, player.getEyeLocation().getBlockY());
            callAndVisualize(event);
        }
    }

    /**
     * Call a {@link BoundaryVisualizationEvent} and use the resulting values to create and apply a visualization.
     *
     * @param event the {@code BoundaryVisualizationEvent}
     */
    public static void callAndVisualize(@NotNull BoundaryVisualizationEvent event) {
        Bukkit.getPluginManager().callEvent(event);

        Player player = event.getPlayer();
        IntVector center = event.getCenter();
        if (!CompatUtil.ownsChunk(player.getWorld(), center.x() >> 4, center.z() >> 4)) return;
        PlayerData playerData = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
        BoundaryVisualization currentVisualization = playerData.getVisibleBoundaries();

        Collection<Boundary> boundaries = event.getBoundaries();
        boundaries.removeIf(Objects::isNull);

        // Check if water transparency state has changed (player entered/exited water)
        boolean currentWaterTransparent = event.getCenter().toBlock(player.getWorld()).getType() == org.bukkit.Material.WATER;
        boolean cachedWaterTransparent = currentVisualization instanceof com.griefprevention.visualization.impl.FakeBlockVisualization
                && ((com.griefprevention.visualization.impl.FakeBlockVisualization) currentVisualization).isWaterTransparent();

        // If this is effectively the same visualization, keep the current one instead of
        // reverting and reapplying it.
        if (boundaries.isEmpty() || (currentVisualization != null
                && currentVisualization.elements.equals(boundaries)
                && !containsShapedClaim(boundaries)
                && currentWaterTransparent == cachedWaterTransparent
                && currentVisualization.visualizeFrom.distanceSquared(event.getCenter()) < 165
                && currentVisualization.canReuse(player)))
        {
            return;
        }

        // Always clear the current visualization first to prevent duplicates
        // This ensures old visualizations are properly cleaned up
        if (currentVisualization != null) {
            playerData.setVisibleBoundaries(null);
        }

        BoundaryVisualization visualization = event.getProvider().create(player.getWorld(), event.getCenter(), event.getHeight());
        visualization.elements.addAll(boundaries);

        // If they are online and in the same world as the visualization, display the visualization next tick.
        if (visualization.canVisualize(player))
        {
            SchedulerUtil.runLaterEntity(
                    GriefPrevention.instance,
                    player,
                    new DelayedVisualizationTask(visualization, playerData, event),
                    1L);
        }
    }

    /** Re-select the provider for an active view without clearing the player's editing session. */
    public static void refreshGlow(@NotNull Player player, @NotNull PlayerData data)
    {
        BoundaryVisualization current = data.getVisibleBoundaries();
        if (current == null || !current.canVisualize(player)) return;
        IntVector origin = current.visualizeFrom;
        if (!CompatUtil.ownsChunk(current.world, origin.x() >> 4, origin.z() >> 4)) return;

        // Addons may supply a renderer or remove boundaries. Give them a copy, just like a new view.
        BoundaryVisualizationEvent event = new BoundaryVisualizationEvent(player, current.elements, current.height);
        Bukkit.getPluginManager().callEvent(event);
        if (data.getVisibleBoundaries() != current || !current.canVisualize(player)) return;
        event.getBoundaries().removeIf(Objects::isNull);
        if (event.getBoundaries().isEmpty()) return;
        BoundaryVisualization next = event.getProvider().create(current.world, origin, current.height);
        if (next == current) return;
        next.elements.addAll(event.getBoundaries());
        next.expiry = current.expiry;
        // apply() swaps the two views and reverts the old one exactly once. Going through null
        // here would discard an in-progress shaped preview and leave a gap before the redraw.
        new DelayedVisualizationTask(next, data, event).run();
    }

    private static boolean containsShapedClaim(@NotNull Collection<Boundary> boundaries)
    {
        return boundaries.stream()
                .map(Boundary::claim)
                .filter(Objects::nonNull)
                .anyMatch(Claim::isShaped);
    }

    private static final class DelayedVisualizationTask implements Runnable
    {
        private final @NotNull BoundaryVisualization visualization;
        private final @NotNull PlayerData playerData;
        private final @NotNull BoundaryVisualizationEvent event;

        private DelayedVisualizationTask(
                @NotNull BoundaryVisualization visualization,
                @NotNull PlayerData playerData,
                @NotNull BoundaryVisualizationEvent event)
        {
            this.visualization = visualization;
            this.playerData = playerData;
            this.event = event;
        }

        @Override
        public void run()
        {
            // The entity scheduler follows a teleport. The previous region may still be
            // loaded by another viewer, but its terrain is no longer ours to read.
            IntVector center = visualization.visualizeFrom;
            if (!visualization.canVisualize(event.getPlayer())
                    || !CompatUtil.ownsChunk(visualization.world, center.x() >> 4, center.z() >> 4)) return;
            try
            {
                visualization.apply(event.getPlayer(), playerData);
            }
            catch (Exception exception)
            {
                if (BoundaryVisualizationEvent.isDefaultProvider(event.getProvider()))
                {
                    // If the provider is our own, log normally.
                    GriefPrevention.instance.getLogger().log(Level.WARNING, "Exception visualizing claim", exception);
                    return;
                }

                // Otherwise, add an extra hint that the problem is not with GP.
                GriefPrevention.AddLogEntry(
                        String.format(
                                "External visualization provider %s caused %s: %s",
                                event.getProvider().getClass().getName(),
                                exception.getClass().getName(),
                                exception.getCause()),
                        CustomLogEntryTypes.Exception);
                GriefPrevention.instance.getLogger().log(
                        Level.WARNING,
                        "Exception visualizing claim using external provider",
                        exception);

                // Fall through to default provider.
                BoundaryVisualization fallback = BoundaryVisualizationEvent
                        .defaultProviderFor(event.getPlayer())
                        .create(event.getPlayer().getWorld(), event.getCenter(), event.getHeight());
                event.getBoundaries().stream().filter(Objects::nonNull).forEach(fallback.elements::add);
                fallback.apply(event.getPlayer(), playerData);
            }
        }

    }

}

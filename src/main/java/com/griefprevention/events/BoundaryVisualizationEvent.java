package com.griefprevention.events;

import com.griefprevention.compat.ClientVersionCompat;
import com.griefprevention.util.IntVector;
import com.griefprevention.visualization.Boundary;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationProvider;
import com.griefprevention.visualization.impl.AntiCheatCompatVisualization;
import com.griefprevention.visualization.impl.FakeBlockVisualization;
import com.griefprevention.visualization.impl.GlowingVisualization;
import com.griefprevention.visualization.impl.LegacyFakeBlockVisualization;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashSet;

/**
 * An {@link org.bukkit.event.Event Event} called when a {@link Player} receives {@link Boundary} visuals.
 */
public class BoundaryVisualizationEvent extends PlayerEvent
{

    private static boolean hasBlockData()
    {
        try {
            Class.forName("org.bukkit.block.data.BlockData");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static boolean hasBlockDisplay()
    {
        try {
            Class.forName("org.bukkit.entity.BlockDisplay");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * The default provider, which picks a visualization from the server's configuration alone.
     *
     * @see #defaultProviderFor(Player) for one that also respects the viewer's client version
     */
    public static final VisualizationProvider DEFAULT_PROVIDER = new DefaultProvider(null);

    /**
     * Get the default provider for a particular viewer.
     *
     * @param player the {@link Player} receiving visuals, or null to consider only the configuration
     * @return the provider
     */
    public static @NotNull VisualizationProvider defaultProviderFor(@Nullable Player player) {
        return new DefaultProvider(player);
    }

    /**
     * Whether a provider is GriefPrevention's own, rather than one supplied by another plugin.
     *
     * @param provider the provider
     * @return true if the provider is GriefPrevention's
     */
    public static boolean isDefaultProvider(@Nullable VisualizationProvider provider) {
        return provider instanceof DefaultProvider;
    }

    private static final class DefaultProvider implements VisualizationProvider {

        private final @Nullable Player player;

        private DefaultProvider(@Nullable Player player) {
            this.player = player;
        }

        @Override
        public @NotNull BoundaryVisualization create(
                @NotNull World world,
                @NotNull IntVector visualizeFrom,
                int height) {
            // 1.8.8 fallback: use NMS packet-based visualization since BlockData doesn't exist.
            // Ignores all config options (glow, anticheat) since those APIs do not exist on 1.8.8.
            if (!hasBlockData()) {
                return new LegacyFakeBlockVisualization(world, visualizeFrom, height);
            }

            // Glow requires BlockDisplay entities (1.19.4+) on both the server and the viewer's
            // client - a server running ViaVersion may be showing this claim to an older client,
            // which renders the displays as blocks nudged out of alignment. On older versions
            // (1.13-1.19.3), fall through to non-glow visualizations even if config_visualizationGlow
            // is true.
            boolean anticheatEnabled = GriefPrevention.instance.config_visualizationAntiCheatCompat;
            PlayerData playerData = player == null ? null : GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
            boolean glowEnabled = GriefPrevention.instance.config_visualizationGlow
                    && (playerData == null || playerData.isGlowEnabled())
                    && hasBlockDisplay()
                    && ClientVersionCompat.supportsBlockDisplay(player);

            // If both AntiCheat compatibility and glow are enabled, create a custom visualization that combines both
            if (anticheatEnabled && glowEnabled) {
                return new GlowingVisualization(world, visualizeFrom, height) {
                    @Override
                    protected boolean isTransparent(@NotNull Block block) {
                        if (isPathBlock(block.getType())) {
                            return false;
                        }

                        // Use AntiCheat's transparency check
                        return CompatUtil.hasPartialCollision(block);
                    }
                };
            }
            // If only AntiCheat compatibility is enabled
            if (anticheatEnabled) {
                return new AntiCheatCompatVisualization(world, visualizeFrom, height);
            }
            // If only glow is enabled
            if (glowEnabled) {
                return new GlowingVisualization(world, visualizeFrom, height);
            }
            // Default to FakeBlockVisualization (or AntiCheat/legacy variants selected above)
            return new FakeBlockVisualization(world, visualizeFrom, height);
        }
    }

    private final @NotNull Collection<Boundary> boundaries;
    private final int height;
    private @NotNull VisualizationProvider provider;

    /**
     * Construct a new {@code BoundaryVisualizationEvent} for a group of {@link Boundary Boundaries} using the default
     * visualization provider.
     *
     * @param player the {@link Player} receiving visuals
     * @param boundaries the {@code Boundaries} to visualize
     * @param height the height at which the visualization was initiated
     */
    public BoundaryVisualizationEvent(
            @NotNull Player player,
            @NotNull Collection<Boundary> boundaries,
            int height
    ) {
        this(player, boundaries, height, defaultProviderFor(player));
    }

    /**
     *
     * Construct a new {@code BoundaryVisualizationEvent} for a group of {@link Boundary Boundaries}.
     *
     * @param player the {@link Player} receiving visuals
     * @param boundaries the {@code Boundaries} to visualize
     * @param height the height at which the visualization was initiated
     * @param provider the {@link VisualizationProvider}
     */
    public BoundaryVisualizationEvent(
            @NotNull Player player,
            @NotNull Collection<Boundary> boundaries,
            int height,
            @NotNull VisualizationProvider provider
    ) {
        super(player);
        this.boundaries = new HashSet<>(boundaries);
        this.height = height;
        this.provider = provider;
    }

    /**
     * Get the {@link Boundary Boundaries} to visualize.
     * The collection is mutable, addons may add or remove elements as they see fit.
     *
     * @return the {@code Boundaries} to visualize
     */
    public @NotNull Collection<Boundary> getBoundaries()
    {
        return boundaries;
    }

    /**
     * Get the center of the visualization area.
     *
     * @return the coordinates of the center of the visualization
     */
    public @NotNull IntVector getCenter()
    {
        return new IntVector(player.getLocation());
    }

    /**
     * Get the height at which the visualization was initiated.
     *
     * @return the height at which the visualization was initiated
     */
    public int getHeight()
    {
        return height;
    }

    /**
     * Get the {@link VisualizationProvider} used to create the {@link BoundaryVisualization} after event completion.
     *
     * @return the {@code VisualizationProvider}
     */
    public @NotNull VisualizationProvider getProvider()
    {
        return provider;
    }

    /**
     * Set the {@link VisualizationProvider} used to create the {@link BoundaryVisualization} after event completion.
     *
     * @param provider the {@code VisualizationProvider}
     */
    public void setProvider(@NotNull VisualizationProvider provider)
    {
        this.provider = provider;
    }

    // Listenable event requirements
    private static final HandlerList HANDLERS = new HandlerList();

    public static HandlerList getHandlerList()
    {
        return HANDLERS;
    }

    @Override
    public @NotNull HandlerList getHandlers()
    {
        return HANDLERS;
    }

}

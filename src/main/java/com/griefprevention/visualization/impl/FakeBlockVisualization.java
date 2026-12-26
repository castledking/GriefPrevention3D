package com.griefprevention.visualization.impl;

import com.griefprevention.compat.ClientVersionCompat;
import com.griefprevention.compat.MaterialTagCompat;
import com.griefprevention.geometry.OrthogonalEdge2i;
import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.util.IntVector;
import com.griefprevention.visualization.BlockBoundaryRenderer;
import com.griefprevention.visualization.BlockBoundaryVisualization;
import com.griefprevention.visualization.Boundary;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * A {@link BoundaryVisualization} implementation that displays clientside blocks along
 * {@link com.griefprevention.visualization.Boundary Boundaries}.
 */
public class FakeBlockVisualization extends BlockBoundaryVisualization {

    protected boolean waterTransparent;

    /**
     * Construct a new {@code FakeBlockVisualization}.
     *
     * @param world the {@link World} being visualized in
     * @param visualizeFrom the {@link IntVector} representing the world coordinate being visualized from
     * @param height the height of the visualization
     */
    public FakeBlockVisualization(@NotNull World world, @NotNull IntVector visualizeFrom, int height) {
        super(world, visualizeFrom, height);
        // Water is considered transparent based on whether the player's feet are in water.
        // This matches upstream behavior for determining submerged state.
        waterTransparent = visualizeFrom.toBlock(world).getType() == Material.WATER;
    }

    public boolean isWaterTransparent() {
        return waterTransparent;
    }

    @Override
    protected @NotNull Consumer<@NotNull IntVector> addCornerElements(@NotNull Boundary boundary)
    {
        VisualizationType type = fallbackType(boundary);
        return createElementAdder(
                getBlockRenderer(boundary).createCornerBlockData(boundary),
                type,
                usesExactPlacement(type));
    }

    @Override
    protected @NotNull Consumer<@NotNull IntVector> addSideElements(@NotNull Boundary boundary)
    {
        VisualizationType type = fallbackType(boundary);
        return createElementAdder(
                getBlockRenderer(boundary).createSideBlockData(boundary),
                type,
                usesExactPlacement(type));
    }

    protected @NotNull BlockBoundaryRenderer getBlockRenderer(@NotNull Boundary boundary)
    {
        BlockBoundaryRenderer renderer = boundary.style().getBlockRenderer();
        if (renderer != null)
        {
            return renderer;
        }

        GriefPrevention.instance.getLogger().warning(
                "Visualization style " + boundary.style().getKey()
                        + " has no block renderer; falling back to " + VisualizationType.CLAIM.getKey() + ".");
        return VisualizationType.CLAIM.getBlockRenderer();
    }

    protected @NotNull VisualizationType fallbackType(@NotNull Boundary boundary)
    {
        VisualizationType type = boundary.type();
        return type != null ? type : VisualizationType.CLAIM;
    }

    private boolean usesExactPlacement(@NotNull VisualizationType type)
    {
        return type == VisualizationType.SUBDIVISION_3D
                || type == VisualizationType.CONFLICT_ZONE_3D
                || type == VisualizationType.ADMIN_CLAIM_3D
                || type == VisualizationType.INITIALIZE_ZONE_3D;
    }

    /**
     * Create an element-adder consumer, allowing subclasses to inject alternative behaviour.
     */
    protected @NotNull Consumer<@NotNull IntVector> createElementAdder(
        @NotNull BlockData fakeData,
        @NotNull VisualizationType type,
        boolean exactPlacement
    ) {
        return exactPlacement ? addExactBlockElement(fakeData, type) : addBlockElement(fakeData, type);
    }

    @Override
    protected void draw(@NotNull Player player, @NotNull Boundary boundary) {
        VisualizationType type = boundary.type();
        // Use 3D-specific drawing for 3D subdivisions, 3D conflict zones, and 3D admin claims
        boolean is3DType = type == VisualizationType.SUBDIVISION_3D
                || type == VisualizationType.CONFLICT_ZONE_3D
                || type == VisualizationType.ADMIN_CLAIM_3D
                || type == VisualizationType.INITIALIZE_ZONE_3D
                || (type == VisualizationType.ADMIN_CLAIM
                    && boundary.claim() != null
                    && boundary.claim().is3D());
        if (is3DType) {
            drawRespectingYBoundaries(player, boundary);
        } else if (type == VisualizationType.RESTORE_NATURE) {
            drawRestoreNature(player, boundary);
        } else {
            // Always use the original visualization position, not the player's current position
            // This prevents side markers from moving with the player
            super.draw(player, boundary);
        }
    }

    private int restoreNatureHeight(int x, int z, @NotNull Player player) {
        int targetY = this.height;
        if (targetY <= GriefPrevention.getWorldMinY(world)) {
            targetY = player.getEyeLocation().getBlockY();
        }
        if (world.getEnvironment() != World.Environment.NETHER && CompatUtil.ownsChunk(world, x >> 4, z >> 4)) {
            try {
                int highest = world.getHighestBlockYAt(x, z);
                if (highest > GriefPrevention.getWorldMinY(world)) {
                    return highest;
                }
            } catch (Throwable ignored) {
            }
        }
        return targetY;
    }

    /**
     * Draw restore nature visualization with directional lime glazed terracotta corners.
     * Corner directions:
     * - South East (maxX, maxZ): facing south
     * - South West (minX, maxZ): facing west
     * - North West (minX, minZ): facing north
     * - North East (maxX, minZ): facing east
     */
    protected void drawRestoreNature(@NotNull Player player, @NotNull Boundary boundary) {
        BoundingBox area = boundary.bounds();
        VisualizationType type = fallbackType(boundary);

        // Create display zone
        final int displayZoneRadius = 75;
        int baseX = this.visualizeFrom.x();
        int baseZ = this.visualizeFrom.z();
        BoundingBox displayZoneArea = new BoundingBox(
            new IntVector(baseX - displayZoneRadius, GriefPrevention.getWorldMinY(world), baseZ - displayZoneRadius),
            new IntVector(baseX + displayZoneRadius, GriefPrevention.getWorldMaxY(world), baseZ + displayZoneRadius)
        );
        BoundingBox displayZone = displayZoneArea.intersection(area);
        if (displayZone == null) return;

        Consumer<@NotNull IntVector> addSide = addSideElements(boundary);

        // Add stub blocks (emerald) next to corners, using surface height so markers do not sink underground
        if (area.getLength() > 2) {
            addDisplayed(displayZone, new IntVector(area.getMinX() + 1, restoreNatureHeight(area.getMinX() + 1, area.getMaxZ(), player), area.getMaxZ()), addSide);
            addDisplayed(displayZone, new IntVector(area.getMinX() + 1, restoreNatureHeight(area.getMinX() + 1, area.getMinZ(), player), area.getMinZ()), addSide);
            addDisplayed(displayZone, new IntVector(area.getMaxX() - 1, restoreNatureHeight(area.getMaxX() - 1, area.getMaxZ(), player), area.getMaxZ()), addSide);
            addDisplayed(displayZone, new IntVector(area.getMaxX() - 1, restoreNatureHeight(area.getMaxX() - 1, area.getMinZ(), player), area.getMinZ()), addSide);
        }
        if (area.getWidth() > 2) {
            addDisplayed(displayZone, new IntVector(area.getMinX(), restoreNatureHeight(area.getMinX(), area.getMinZ() + 1, player), area.getMinZ() + 1), addSide);
            addDisplayed(displayZone, new IntVector(area.getMaxX(), restoreNatureHeight(area.getMaxX(), area.getMinZ() + 1, player), area.getMinZ() + 1), addSide);
            addDisplayed(displayZone, new IntVector(area.getMinX(), restoreNatureHeight(area.getMinX(), area.getMaxZ() - 1, player), area.getMaxZ() - 1), addSide);
            addDisplayed(displayZone, new IntVector(area.getMaxX(), restoreNatureHeight(area.getMaxX(), area.getMaxZ() - 1, player), area.getMaxZ() - 1), addSide);
        }

        // Add corners with directional lime glazed terracotta (or lime wool for clients < 1.10 / < 1.12)
        // South West Corner (minX, maxZ): facing west
        int swY = restoreNatureHeight(area.getMinX(), area.getMaxZ(), player);
        addDirectionalCorner(displayZone, new IntVector(area.getMinX(), swY, area.getMaxZ()), BlockFace.WEST, type, player);
        // South East Corner (maxX, maxZ): facing south
        int seY = restoreNatureHeight(area.getMaxX(), area.getMaxZ(), player);
        addDirectionalCorner(displayZone, new IntVector(area.getMaxX(), seY, area.getMaxZ()), BlockFace.SOUTH, type, player);
        // North West Corner (minX, minZ): facing north
        int nwY = restoreNatureHeight(area.getMinX(), area.getMinZ(), player);
        addDirectionalCorner(displayZone, new IntVector(area.getMinX(), nwY, area.getMinZ()), BlockFace.NORTH, type, player);
        // North East Corner (maxX, minZ): facing east
        int neY = restoreNatureHeight(area.getMaxX(), area.getMinZ(), player);
        addDirectionalCorner(displayZone, new IntVector(area.getMaxX(), neY, area.getMinZ()), BlockFace.EAST, type, player);
    }

    /**
     * Add a directional lime glazed terracotta corner block (or lime wool for clients on < 1.10 / < 1.12).
     */
    protected void addDirectionalCorner(
        @NotNull BoundingBox displayZone,
        @NotNull IntVector coordinate,
        @NotNull BlockFace facing,
        @NotNull VisualizationType type,
        @NotNull Player player
    ) {
        if (!isAccessible(displayZone, coordinate)) return;

        BlockData fakeData;
        if (ClientVersionCompat.isPreGlazedTerracotta(player)) {
            fakeData = Material.LIME_WOOL.createBlockData();
        } else {
            fakeData = Material.LIME_GLAZED_TERRACOTTA.createBlockData();
            if (fakeData instanceof Directional) {
                ((Directional) fakeData).setFacing(facing);
            }
        }
        createElementAdder(fakeData, type, false).accept(coordinate);
    }

    /**
     * Add a directional lime glazed terracotta corner block.
     */
    protected void addDirectionalCorner(
        @NotNull BoundingBox displayZone,
        @NotNull IntVector coordinate,
        @NotNull BlockFace facing,
        @NotNull VisualizationType type
    ) {
        if (!isAccessible(displayZone, coordinate)) return;

        BlockData fakeData = Material.LIME_GLAZED_TERRACOTTA.createBlockData();
        if (fakeData instanceof Directional) {
            ((Directional) fakeData).setFacing(facing);
        }
        createElementAdder(fakeData, type, false).accept(coordinate);
    }

    /**
     * Draw a 3D subdivision boundary while respecting Y boundaries and limiting visualization
     * to only one block above and below the subclaim's Y limits.
     */
    private void drawRespectingYBoundaries(@NotNull Player player, @NotNull Boundary boundary) {
        BoundingBox area = boundary.bounds();
        Claim claim = boundary.claim();

        if (claim == null || !claim.is3D()) {
            // Fallback to default behavior if claim is null or not 3D
            super.draw(player, boundary);
            return;
        }

        // Get the Y boundaries of the 3D subclaim
        int claimMinY = area.getMinY();
        int claimMaxY = area.getMaxY();

        // Replicate display zone logic (default values: displayZoneRadius=75)
        final int displayZoneRadius = 75;
        // Use the original visualizeFrom position, not player's current position to prevent movement
        int baseX = this.visualizeFrom.x();
        int baseZ = this.visualizeFrom.z();
        // For 3D subdivisions, ensure we include the entire claim's vertical span so both top and bottom are shown.
        int worldMinY = GriefPrevention.getWorldMinY(world);
        int worldMaxY = GriefPrevention.getWorldMaxY(world);
        int minShowY = Math.max(worldMinY, claimMinY - 1);
        int maxShowY = Math.min(worldMaxY, claimMaxY + 1);
        BoundingBox displayZoneArea = new BoundingBox(
            new IntVector(baseX - displayZoneRadius, minShowY, baseZ - displayZoneRadius),
            new IntVector(baseX + displayZoneRadius, maxShowY, baseZ + displayZoneRadius)
        );

        // Trim to area - allows for simplified display containment check later.
        BoundingBox displayZone = displayZoneArea.intersection(area);

        // If area is not inside display zone, there is nothing to display.
        if (displayZone == null) return;

        Consumer<@NotNull IntVector> addCorner = addCornerElements(boundary);
        Consumer<@NotNull IntVector> addSide = addSideElements(boundary);

        Set<IntVector> corners = new LinkedHashSet<>();
        Set<IntVector> sides = new LinkedHashSet<>();
        if (claim.isShapedSubdivision()) {
            planShaped3DMarkers(area, claim.getBoundaryPolygon(), corners, sides);
        } else {
            plan3DMarkers(area, worldMinY, worldMaxY, corners, sides);
        }

        for (IntVector sideVector : sides) {
            addDisplayed3D(displayZone, sideVector, addSide);
        }
        for (IntVector cornerVector : corners) {
            addDisplayed3D(displayZone, cornerVector, addCorner);
        }
    }

    /** Mark both faces of the actual outline, including the inward turns of concave shapes. */
    static void planShaped3DMarkers(@NotNull BoundingBox area, @NotNull OrthogonalPolygon polygon,
            @NotNull Set<IntVector> corners, @NotNull Set<IntVector> sides) {
        int minY = area.getMinY();
        int maxY = area.getMaxY();
        for (int y : minY == maxY ? new int[] {minY} : new int[] {minY, maxY}) {
            for (OrthogonalEdge2i edge : polygon.edges()) {
                OrthogonalPoint2i start = edge.start();
                OrthogonalPoint2i end = edge.end();
                corners.add(new IntVector(start.x(), y, start.z()));
                if (maxY - minY >= 2) {
                    sides.add(new IntVector(start.x(), y == minY ? y + 1 : y - 1, start.z()));
                }
                if (edge.length() > 1) {
                    int dx = Integer.compare(end.x(), start.x());
                    int dz = Integer.compare(end.z(), start.z());
                    sides.add(new IntVector(start.x() + dx, y, start.z() + dz));
                    sides.add(new IntVector(end.x() - dx, y, end.z() - dz));
                }
            }
        }
        sides.removeAll(corners);
    }

    /**
     * Plan the blocks that mark a 3D area: its eight corners, and next to each corner a short marker along every
     * axis the area is long enough on.
     *
     * <p>Very small claims put several markers on the same block: a one-block-wide ring collapses into a column,
     * a one-layer claim has the same top and bottom ring, and the rings of a two-layer claim touch. Every block
     * is planned once with corners winning, so the preview shows the claim's real shape instead of whichever
     * overlapping marker the client happened to draw.
     */
    static void plan3DMarkers(
        @NotNull BoundingBox area,
        int worldMinY,
        int worldMaxY,
        @NotNull Set<IntVector> corners,
        @NotNull Set<IntVector> sides
    ) {
        int minY = area.getMinY();
        int maxY = area.getMaxY();

        // We only render at the top and bottom Y boundaries for 3D subdivisions.
        int[] yLevels = minY == maxY ? new int[] { minY } : new int[] { minY, maxY };
        for (int y : yLevels) {
            if (y < worldMinY || y > worldMaxY) continue;

            // Short directional side markers next to corners only (no full ring)
            if (area.getLength() > 2) {
                sides.add(new IntVector(area.getMinX() + 1, y, area.getMaxZ()));
                sides.add(new IntVector(area.getMinX() + 1, y, area.getMinZ()));
                sides.add(new IntVector(area.getMaxX() - 1, y, area.getMaxZ()));
                sides.add(new IntVector(area.getMaxX() - 1, y, area.getMinZ()));
            }
            if (area.getWidth() > 2) {
                sides.add(new IntVector(area.getMinX(), y, area.getMinZ() + 1));
                sides.add(new IntVector(area.getMaxX(), y, area.getMinZ() + 1));
                sides.add(new IntVector(area.getMinX(), y, area.getMaxZ() - 1));
                sides.add(new IntVector(area.getMaxX(), y, area.getMaxZ() - 1));
            }

            // Always add the 4 corners at this Y level
            corners.add(new IntVector(area.getMinX(), y, area.getMaxZ()));
            corners.add(new IntVector(area.getMaxX(), y, area.getMaxZ()));
            corners.add(new IntVector(area.getMinX(), y, area.getMinZ()));
            corners.add(new IntVector(area.getMaxX(), y, area.getMinZ()));

            // One block above the bottom corners and one below the top corners, only when there is a gap between
            // the two rings to put it in.
            if (maxY - minY >= 2) {
                int verticalY = y == minY ? y + 1 : y - 1;
                sides.add(new IntVector(area.getMinX(), verticalY, area.getMaxZ()));
                sides.add(new IntVector(area.getMaxX(), verticalY, area.getMaxZ()));
                sides.add(new IntVector(area.getMinX(), verticalY, area.getMinZ()));
                sides.add(new IntVector(area.getMaxX(), verticalY, area.getMinZ()));
            }
        }

        // Apply corners over sides so corner markers take precedence when markers overlap
        sides.removeAll(corners);
    }

    /**
     * Add a 3D display element if accessible, checking full 3D bounds instead of 2D.
     */
    private void addDisplayed3D(
        @NotNull BoundingBox displayZone,
        @NotNull IntVector coordinate,
        @NotNull Consumer<@NotNull IntVector> addElement
    ) {
        if (coordinate.y() >= displayZone.getMinY() && coordinate.y() <= displayZone.getMaxY()
                && isAccessible(displayZone, coordinate)) {
            addElement.accept(coordinate);
        }
    }

    /**
     * Create a {@link Consumer} that adds a {@link FakeBlockElement} at a terrain-snapped location (not exact coordinates).
     * This is used for most visualization types to ensure blocks appear at visible surface levels.
     *
     * @param fakeData the fake {@link BlockData}
     * @return the function for placing a fake block at a terrain-snapped location
     */
    private @NotNull Consumer<@NotNull IntVector> addBlockElement(
        @NotNull BlockData fakeData,
        @NotNull VisualizationType type
    ) {
        return vector -> {
            Block visibleLocation = getVisibleLocation(vector);
            IntVector location = new IntVector(visibleLocation);
            elements.add(new FakeBlockElement(location, visibleLocation.getBlockData(), fakeData));
            onElementAdded(location, fakeData, type);
        };
    }

    /**
     * Create a {@link Consumer} that adds a {@link FakeBlockElement} exactly at the given {@link IntVector}
     * coordinate without searching for a nearby visible ground block. This is used for 3D subdivision corners
     * so they are highlighted even when floating in air.
     *
     * @param fakeData the fake {@link BlockData}
     * @return the function for placing a fake block at the exact location
     */
    private @NotNull Consumer<@NotNull IntVector> addExactBlockElement(
        @NotNull BlockData fakeData,
        @NotNull VisualizationType type
    ) {
        return vector -> {
            Block exactLocation = vector.toBlock(world);
            IntVector location = new IntVector(exactLocation);
            elements.add(new FakeBlockElement(location, exactLocation.getBlockData(), fakeData));
            onElementAdded(location, fakeData, type);
        };
    }

    /**
     * Hook for subclasses to react when a fake block element is queued for display.
     *
     * @param location the snapped block location for the element
     * @param fakeData the block data that will be sent to players
     * @param type the visualization type associated with the element
     */
    protected void onElementAdded(
        @NotNull IntVector location,
        @NotNull BlockData fakeData,
        @NotNull VisualizationType type
    ) {
        // Default implementation does nothing.
    }

    /**
     * Find a location that should be visible to players. This causes the visualization to "cling" to the ground.
     *
     * @param vector the {@link IntVector} of the display location
     * @return the located {@link Block}
     */
    protected @NotNull Block getVisibleLocation(@NotNull IntVector vector) {
        Block block = vector.toBlock(world);
        BlockFace direction = (isTransparent(block)) ? BlockFace.DOWN : BlockFace.UP;

        while (
            block.getY() >= GriefPrevention.getWorldMinY(world) &&
            block.getY() < GriefPrevention.getWorldMaxY(world) - 1 &&
            (!isTransparent(block.getRelative(BlockFace.UP)) || isTransparent(block))
        ) {
            block = block.getRelative(direction);
        }

        return block;
    }

    /**
     * Helper method for determining if a {@link Block} is transparent from the top down.
     *
     * @param block the {@code Block}
     * @return true if transparent
     */
    protected boolean isTransparent(@NotNull Block block) {
        Material blockMaterial = block.getType();
        if (isPathBlock(blockMaterial)) {
            return false;
        }

        // Custom per-material definitions.
        switch (blockMaterial) {
            case WATER:
                return waterTransparent;
            case SNOW:
                return false;
            default:
                break;
        }

        if (
            blockMaterial.name().equals("AIR") ||
            MaterialTagCompat.isTagged("FENCES", blockMaterial) ||
            MaterialTagCompat.isTagged("FENCE_GATES", blockMaterial) ||
            MaterialTagCompat.isTagged("SIGNS", blockMaterial) ||
            MaterialTagCompat.isTagged("WALLS", blockMaterial) ||
            MaterialTagCompat.isTagged("WALL_SIGNS", blockMaterial)
        ) return true;

        @SuppressWarnings("deprecation")
        boolean transparent = block.getType().isTransparent();
        return transparent;
    }

    protected static boolean isPathBlock(@NotNull Material material) {
        String materialName = material.name();
        return materialName.equals("DIRT_PATH") || materialName.equals("GRASS_PATH");
    }
}

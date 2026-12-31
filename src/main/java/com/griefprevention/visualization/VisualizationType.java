package com.griefprevention.visualization;

import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Constants for types of boundaries.
 */
public enum VisualizationType implements VisualizationStyle
{

    /** Boundaries for a user claim. */
    CLAIM("griefprevention:claim"),
    /** Boundaries for an administrative claim. */
    ADMIN_CLAIM("griefprevention:admin_claim"),
    /** Boundaries for a 3D administrative claim with vertical limits. */
    ADMIN_CLAIM_3D("griefprevention:admin_claim_3d"),
    /** Boundaries for a claim subdivision. */
    SUBDIVISION("griefprevention:subdivision"),
    /** Boundaries for a 3D claim subdivision with vertical limits. */
    SUBDIVISION_3D("griefprevention:subdivision_3d"),
    /** Boundaries for a new claim area. */
    INITIALIZE_ZONE("griefprevention:initialize_zone"),
    /** Boundaries for a new 3D claim area (exact Y placement). */
    INITIALIZE_ZONE_3D("griefprevention:initialize_zone_3d"),
    /** Boundaries for a conflicting area. */
    CONFLICT_ZONE("griefprevention:conflict_zone"),
    /** Boundaries for a conflicting 3D subdivision area. */
    CONFLICT_ZONE_3D("griefprevention:conflict_zone_3d"),
    /** Boundaries showing a restored nature area. */
    RESTORE_NATURE("griefprevention:restore_nature"),
    /** Gold and glowstone on both faces of a player-owned volume. */
    CLAIM_3D("griefprevention:claim_3d");

    public static @NotNull VisualizationType forClaim(@NotNull Claim claim)
    {
        if (claim.parent != null) return claim.is3D() ? SUBDIVISION_3D : SUBDIVISION;
        if (claim.isAdminClaim()) return claim.is3D() ? ADMIN_CLAIM_3D : ADMIN_CLAIM;
        return claim.is3D() ? CLAIM_3D : CLAIM;
    }

    private final @NotNull String key;
    private BlockBoundaryRenderer blockRenderer;

    VisualizationType(@NotNull String key)
    {
        this.key = key;
    }

    @Override
    public @NotNull String getKey()
    {
        return key;
    }

    /**
     * Get the block renderer for this visualization type.
     * Lazy initialization to handle 1.8.8 compatibility.
     */
    @Override
    public @NotNull BlockBoundaryRenderer getBlockRenderer()
    {
        if (blockRenderer == null) {
            blockRenderer = createBlockRenderer();
        }
        return blockRenderer;
    }

    private @NotNull BlockBoundaryRenderer createBlockRenderer()
    {
        boolean hasBlockData = hasBlockData();

        switch (this) {
            case CLAIM:
            case CLAIM_3D:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.GLOWSTONE),
                        () -> createBlockData(hasBlockData, Material.GOLD_BLOCK));
            case ADMIN_CLAIM:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.GLOWSTONE),
                        () -> createBlockData(hasBlockData, Material.PUMPKIN));
            case ADMIN_CLAIM_3D:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.GLOWSTONE),
                        () -> createBlockData(hasBlockData, Material.PUMPKIN));
            case SUBDIVISION:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.IRON_BLOCK),
                        () -> createBlockData(hasBlockData, Material.WHITE_WOOL));
            case SUBDIVISION_3D:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.IRON_BLOCK),
                        () -> createBlockData(hasBlockData, Material.WHITE_WOOL));
            case INITIALIZE_ZONE:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.DIAMOND_BLOCK),
                        () -> createBlockData(hasBlockData, Material.DIAMOND_BLOCK));
            case INITIALIZE_ZONE_3D:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.DIAMOND_BLOCK),
                        () -> createBlockData(hasBlockData, Material.DIAMOND_BLOCK));
            case CONFLICT_ZONE:
                return blockRenderer(
                        () -> {
                            BlockData fakeData = createBlockData(hasBlockData, Material.REDSTONE_ORE);
                            if (fakeData instanceof Lightable) {
                                ((Lightable) fakeData).setLit(true);
                            }
                            return fakeData;
                        },
                        () -> createBlockData(hasBlockData, Material.NETHERRACK));
            case CONFLICT_ZONE_3D:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.REDSTONE_ORE),
                        () -> createBlockData(hasBlockData, Material.NETHERRACK));
            case RESTORE_NATURE:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.LIME_GLAZED_TERRACOTTA),
                        () -> createBlockData(hasBlockData, Material.EMERALD_BLOCK));
            default:
                return blockRenderer(
                        () -> createBlockData(hasBlockData, Material.GLOWSTONE),
                        () -> createBlockData(hasBlockData, Material.GOLD_BLOCK));
        }
    }

    public static @Nullable VisualizationType fromKey(@NotNull String key)
    {
        String normalizedKey = Objects.requireNonNull(key, "key").trim().toLowerCase(Locale.ROOT);
        for (VisualizationType type : values())
        {
            if (type.key.equals(normalizedKey))
            {
                return type;
            }
        }
        return null;
    }

    private static @NotNull BlockBoundaryRenderer blockRenderer(
            @NotNull Supplier<BlockData> cornerSupplier,
            @NotNull Supplier<BlockData> sideSupplier)
    {
        return new BlockBoundaryRenderer()
        {
            @Override
            public @NotNull BlockData createCornerBlockData(@NotNull Boundary boundary)
            {
                return cornerSupplier.get();
            }

            @Override
            public @NotNull BlockData createSideBlockData(@NotNull Boundary boundary)
            {
                return sideSupplier.get();
            }
        };
    }

    /**
     * Check if BlockData API is available (1.13+).
     */
    private static boolean hasBlockData() {
        try {
            Class.forName("org.bukkit.block.data.BlockData");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * Safely create BlockData for a material. Returns null if BlockData doesn't exist (1.8.8).
     */
    private static @Nullable BlockData createBlockData(boolean hasBlockData, Material material) {
        if (!hasBlockData) {
            return null;
        }
        try {
            return material.createBlockData();
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            return null;
        }
    }
}

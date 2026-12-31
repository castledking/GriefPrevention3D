package com.griefprevention.claims;

import com.griefprevention.protection.ExplosionProtectionSettings.ClaimWorldMode;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The claim-tool and visualization subset of config.yml consumed by native adapters. */
public final class ClaimToolSettings
{
    public static final String DEFAULT_INVESTIGATION_TOOL = "STICK";
    public static final String DEFAULT_MODIFICATION_TOOL = "GOLDEN_SHOVEL";
    public static final int DEFAULT_MINIMUM_WIDTH = 5;
    public static final int DEFAULT_MINIMUM_AREA = 100;

    private final @NotNull String investigationTool;
    private final @NotNull String modificationTool;
    private final int minimumWidth;
    private final int minimumArea;
    private final boolean visualizationGlow;
    private final @NotNull Map<String, ClaimWorldMode> worldModes;
    private final boolean allow3DClaims;
    private final boolean allowBasicClaims;
    private final int maximum3DClaimHeight;
    private final int minimum3DClaimSize;
    private final boolean allow3DSubdivisions;
    private final @NotNull ShapedClaimSettings shaped;
    private final boolean allowNestedSubdivisions;

    public ClaimToolSettings(
            @NotNull String investigationTool,
            @NotNull String modificationTool,
            int minimumWidth,
            int minimumArea,
            boolean visualizationGlow,
            @NotNull Map<String, ClaimWorldMode> worldModes,
            boolean allow3DSubdivisions,
            @NotNull ShapedClaimSettings shaped)
    {
        this(investigationTool, modificationTool, minimumWidth, minimumArea, visualizationGlow, worldModes,
                allow3DSubdivisions, shaped, false);
    }

    public ClaimToolSettings(
            @NotNull String investigationTool,
            @NotNull String modificationTool,
            int minimumWidth,
            int minimumArea,
            boolean visualizationGlow,
            @NotNull Map<String, ClaimWorldMode> worldModes,
            boolean allow3DSubdivisions,
            @NotNull ShapedClaimSettings shaped,
            boolean allowNestedSubdivisions)
    {
        this(investigationTool, modificationTool, minimumWidth, minimumArea, visualizationGlow, worldModes,
                allow3DSubdivisions, shaped, allowNestedSubdivisions, false, ClaimDimensions.DEFAULT_MINIMUM_3D);
    }

    public ClaimToolSettings(
            @NotNull String investigationTool,
            @NotNull String modificationTool,
            int minimumWidth,
            int minimumArea,
            boolean visualizationGlow,
            @NotNull Map<String, ClaimWorldMode> worldModes,
            boolean allow3DSubdivisions,
            @NotNull ShapedClaimSettings shaped,
            boolean allowNestedSubdivisions,
            boolean allow3DClaims,
            int minimum3DClaimSize)
    {
        this(investigationTool, modificationTool, minimumWidth, minimumArea, visualizationGlow, worldModes,
                allow3DSubdivisions, shaped, allowNestedSubdivisions, allow3DClaims, minimum3DClaimSize, true, 0);
    }

    public ClaimToolSettings(
            @NotNull String investigationTool,
            @NotNull String modificationTool,
            int minimumWidth,
            int minimumArea,
            boolean visualizationGlow,
            @NotNull Map<String, ClaimWorldMode> worldModes,
            boolean allow3DSubdivisions,
            @NotNull ShapedClaimSettings shaped,
            boolean allowNestedSubdivisions,
            boolean allow3DClaims,
            int minimum3DClaimSize,
            boolean allowBasicClaims,
            int maximum3DClaimHeight)
    {
        this.allowBasicClaims = allowBasicClaims;
        this.maximum3DClaimHeight = Math.max(0, maximum3DClaimHeight);
        this.allow3DClaims = allow3DClaims || !allowBasicClaims;
        this.minimum3DClaimSize = Math.max(1, minimum3DClaimSize);
        this.investigationTool = investigationTool;
        this.modificationTool = modificationTool;
        this.minimumWidth = minimumWidth;
        this.minimumArea = minimumArea;
        this.visualizationGlow = visualizationGlow;
        this.worldModes = Collections.unmodifiableMap(new LinkedHashMap<>(worldModes));
        this.allow3DSubdivisions = allow3DSubdivisions;
        this.shaped = shaped;
        this.allowNestedSubdivisions = allowNestedSubdivisions;
    }

    public static @NotNull ClaimToolSettings upstreamDefaults()
    {
        return new ClaimToolSettings(
                DEFAULT_INVESTIGATION_TOOL,
                DEFAULT_MODIFICATION_TOOL,
                DEFAULT_MINIMUM_WIDTH,
                DEFAULT_MINIMUM_AREA,
                false,
                Collections.<String, ClaimWorldMode>emptyMap(),
                true,
                ShapedClaimSettings.upstreamDefaults()
        );
    }

    public boolean allowBasicClaims()
    {
        return this.allowBasicClaims;
    }

    /** Inclusive limit for player main claims. Zero means no configured cap. */
    public int maximum3DClaimHeight()
    {
        return this.maximum3DClaimHeight;
    }

    public boolean allow3DClaims()
    {
        return this.allow3DClaims;
    }

    public int minimum3DClaimSize()
    {
        return this.minimum3DClaimSize;
    }

    /** @return whether {@code Claims.Allow3DSubdivisions} lets players make height-limited subdivisions */
    public boolean allow3DSubdivisions()
    {
        return this.allow3DSubdivisions;
    }

    /** @return whether {@code Claims.AllowNestedSubClaims} permits creating children inside subdivisions */
    public boolean allowNestedSubdivisions()
    {
        return this.allowNestedSubdivisions;
    }

    /** @return the shaped-claim switches and minimums */
    public @NotNull ShapedClaimSettings shaped()
    {
        return this.shaped;
    }

    /**
     * @return the configured investigation tool, as a Bukkit material name or namespaced item id
     */
    public @NotNull String investigationTool()
    {
        return this.investigationTool;
    }

    /**
     * @return the configured modification tool, as a Bukkit material name or namespaced item id
     */
    public @NotNull String modificationTool()
    {
        return this.modificationTool;
    }

    public int minimumWidth()
    {
        return this.minimumWidth;
    }

    public int minimumArea()
    {
        return this.minimumArea;
    }

    public boolean visualizationGlow()
    {
        return this.visualizationGlow;
    }

    /**
     * The per-world claim modes from config, keyed by world name. Worlds that are not listed
     * allow claims; {@link #claimsEnabled(String)} is the check the adapters run per world.
     */
    public @NotNull Map<String, ClaimWorldMode> worldModes()
    {
        return this.worldModes;
    }

    /**
     * Whether players may create or edit claims in a world. Unlisted worlds allow it, as they do
     * for explosion protection.
     */
    public boolean claimsEnabled(@NotNull String worldKey)
    {
        return this.worldModes.get(worldKey) != ClaimWorldMode.DISABLED;
    }

    /**
     * Translates a configured tool into a namespaced item id. Bukkit material names such as
     * {@code GOLDEN_SHOVEL} become {@code minecraft:golden_shovel}; names that already carry a
     * namespace, such as a modded item, pass through lowercased.
     */
    public static @NotNull String itemId(@NotNull String configured)
    {
        String trimmed = configured.trim().toLowerCase(Locale.ROOT);
        if (trimmed.contains(":"))
        {
            return trimmed;
        }
        switch (trimmed)
        {
            // Pre-1.13 material names that GriefPrevention configs may still carry.
            case "gold_spade":
                return "minecraft:golden_shovel";
            case "wood_spade":
                return "minecraft:wooden_shovel";
            case "iron_spade":
                return "minecraft:iron_shovel";
            case "diamond_spade":
                return "minecraft:diamond_shovel";
            default:
                return "minecraft:" + trimmed;
        }
    }
}

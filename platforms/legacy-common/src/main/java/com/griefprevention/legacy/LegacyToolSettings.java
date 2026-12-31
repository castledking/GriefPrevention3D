package com.griefprevention.legacy;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimDimensions;
import com.griefprevention.claims.ClaimToolSettings;
import com.griefprevention.claims.ShapedClaimSettings;
import com.griefprevention.claims.ShapedClaimSettings.Shortfall;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

/** Historical clients use numeric item IDs as well as Bukkit material names. */
public final class LegacyToolSettings
{
    public final int minimumWidth, minimumArea, minimum3DClaimSize, maximum3DClaimHeight, distance, radius, visualizationTicks;
    public final String investigationTool, modificationTool;
    public final boolean allowBasicClaims, allow3DClaims, allow3DSubdivisions, allowNestedSubClaims;
    public final ShapedClaimSettings shaped;

    public static void seed(Path data) throws IOException
    {
        LegacyAccounts.seed(data.resolve("config.yml"), true);
    }

    LegacyToolSettings(String input) throws IOException
    {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Map<?, ?> root, claims;
        try
        {
            Object yaml = new Yaml(new SafeConstructor(options)).load(input);
            root = section(section(yaml).get("GriefPrevention"));
            claims = section(root.get("Claims"));
        }
        catch (YAMLException e)
        {
            throw new IOException("Invalid claim tool settings", e);
        }
        minimumWidth = number(claims, "MinimumWidth", ClaimToolSettings.DEFAULT_MINIMUM_WIDTH, 1024);
        minimumArea = number(claims, "MinimumArea", ClaimToolSettings.DEFAULT_MINIMUM_AREA, 1024 * 1024);
        // Older historical builds already allowed shaped and nested claims via commands.
        shaped = new ShapedClaimSettings(flag(claims, "AllowShapedClaims"), flag(claims, "AllowShapedSubClaims"),
                number(claims, "ShapedMinimumWidth", ShapedClaimSettings.DEFAULT_MINIMUM_WIDTH, 1024),
                number(claims, "ShapedMinimumArea", ShapedClaimSettings.DEFAULT_MINIMUM_AREA, 1024 * 1024));
        allowBasicClaims = flag(claims, "AllowBasicClaims");
        allow3DClaims = flag(claims, "Allow3DClaims", false) || !allowBasicClaims;
        minimum3DClaimSize = number(claims, "Minimum3DClaimSize", ClaimDimensions.DEFAULT_MINIMUM_3D, 1024);
        maximum3DClaimHeight = Math.max(0, integer(claims, "Maximum3DClaimHeight", 0));
        allow3DSubdivisions = flag(claims, "Allow3DSubdivisions");
        allowNestedSubClaims = flag(claims, "AllowNestedSubClaims");
        distance = number(claims, "InvestigationDistance", 100, 512);
        radius = number(claims, "NearbyRadius", 150, 512);
        visualizationTicks = number(root, "VisualizationTicks", 200, 12000);
        investigationTool = item(claims, "InvestigationTool", "STICK");
        modificationTool = item(claims, "ModificationTool", "GOLDEN_SHOVEL");
    }

    private static Map<?, ?> section(Object value) throws IOException
    {
        if (value == null) return Collections.emptyMap();
        if (value instanceof Map) return (Map<?, ?>) value;
        throw new IOException("GriefPrevention and Claims must be YAML mappings");
    }

    private static int number(Map<?, ?> map, String key, int fallback, int max) throws IOException
    {
        int value = integer(map, key, fallback);
        if (value > 0 && value <= max) return value;
        throw new IOException(key + " must be an integer from 1 to " + max);
    }

    private static int integer(Map<?, ?> map, String key, int fallback) throws IOException
    {
        Object value = map.get(key);
        if (value == null) return fallback;
        if (value instanceof Integer) return (int) value;
        throw new IOException(key + " must be an integer");
    }

    private static boolean flag(Map<?, ?> claims, String key) throws IOException
    {
        return flag(claims, key, true);
    }

    private static boolean flag(Map<?, ?> claims, String key, boolean fallback) throws IOException
    {
        Object value = claims.get(key);
        if (value == null) return fallback;
        if (value instanceof Boolean) return (Boolean) value;
        throw new IOException(key + " must be true or false");
    }

    private static String item(Map<?, ?> claims, String key, String fallback) throws IOException
    {
        Object value = claims.get(key);
        if (value == null) return fallback;
        if (!(value instanceof String || value instanceof Integer)) throw new IOException("Invalid " + key);
        String name = value.toString().trim().toUpperCase(Locale.ROOT);
        return name.startsWith("MINECRAFT:") ? name.substring(10) : name;
    }

    Shortfall shortfall(ClaimBounds bounds, ClaimBounds old)
    {
        int previous = old == null ? Integer.MAX_VALUE : old.area();
        if (bounds.isShaped())
            return shaped.resizeShortfall(bounds.polygon(), minimumWidth, minimumArea, previous);
        if (bounds.xLength() < minimumWidth || bounds.zLength() < minimumWidth)
            return new Shortfall(Shortfall.Rule.TOO_NARROW, minimumWidth);
        if (bounds.area() < minimumArea && bounds.area() < previous)
            return new Shortfall(Shortfall.Rule.TOO_SMALL, minimumArea);
        return null;
    }

    ClaimBounds defaultBounds(int x, int z, int low, int high)
    {
        // Retain the legacy nine-block default unless the configured minimum needs more.
        int side = Math.max(9, Math.max(minimumWidth, (int) Math.ceil(Math.sqrt(minimumArea))));
        if (!allowBasicClaims) side = Math.max(side, minimum3DClaimSize);
        return ClaimDimensions.centered(x + .5, z + .5, side, side, low, high);
    }
}

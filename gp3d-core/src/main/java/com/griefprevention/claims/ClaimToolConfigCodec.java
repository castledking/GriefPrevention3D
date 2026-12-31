package com.griefprevention.claims;

import com.griefprevention.protection.ExplosionProtectionSettings.ClaimWorldMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads the config.yml fields that shape the claim tools and their visualization. */
public final class ClaimToolConfigCodec
{
    private static final String ROOT = "GriefPrevention";
    private static final String CLAIMS = "Claims";
    private static final String INVESTIGATION_TOOL = "InvestigationTool";
    private static final String MODIFICATION_TOOL = "ModificationTool";
    private static final String MINIMUM_WIDTH = "MinimumWidth";
    private static final String MINIMUM_AREA = "MinimumArea";
    private static final String MODE = "Mode";
    private static final String VISUALIZATION_GLOW = "VisualizationGlow";

    private final Yaml yaml;

    public ClaimToolConfigCodec()
    {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(50);
        options.setNestingDepthLimit(100);
        options.setCodePointLimit(4 * 1024 * 1024);
        this.yaml = new Yaml(new SafeConstructor(options));
    }

    /** Reads {@code GriefPrevention.Economy}, with Paper's defaults. */
    public synchronized @NotNull EconomySettings decodeEconomy(@NotNull String input)
            throws ClaimToolConfigException
    {
        final Object loaded;
        try
        {
            loaded = this.yaml.load(input);
        }
        catch (YAMLException exception)
        {
            throw new ClaimToolConfigException("Invalid config YAML: " + exception.getMessage(), exception);
        }
        if (loaded == null)
        {
            return EconomySettings.upstreamDefaults();
        }

        Map<String, Object> root = optionalMap(stringMap(loaded, "config root").get(ROOT), ROOT);
        Map<String, Object> economy = optionalMap(root.get("Economy"), ROOT + ".Economy");
        double purchaseCost = decimal(economy.get("ClaimBlocksPurchaseCost"),
                EconomySettings.DEFAULT_CLAIM_BLOCKS_PURCHASE_COST,
                ROOT + ".Economy.ClaimBlocksPurchaseCost");
        double sellValue = decimal(economy.get("ClaimBlocksSellValue"),
                EconomySettings.DEFAULT_CLAIM_BLOCKS_SELL_VALUE,
                ROOT + ".Economy.ClaimBlocksSellValue");
        if (purchaseCost < 0.0 || Double.isNaN(purchaseCost) || Double.isInfinite(purchaseCost))
        {
            throw new ClaimToolConfigException(ROOT + ".Economy.ClaimBlocksPurchaseCost must not be negative.");
        }
        if (sellValue < 0.0 || Double.isNaN(sellValue) || Double.isInfinite(sellValue))
        {
            throw new ClaimToolConfigException(ROOT + ".Economy.ClaimBlocksSellValue must not be negative.");
        }
        int maxBonus = integer(economy.get("ClaimBlocksMaxBonus"),
                EconomySettings.DEFAULT_CLAIM_BLOCKS_MAX_BONUS,
                ROOT + ".Economy.ClaimBlocksMaxBonus");
        if (maxBonus < 0)
        {
            maxBonus = 0;
        }
        return new EconomySettings(
                bool(economy.get("ClaimBlocksEnabled"), EconomySettings.DEFAULT_CLAIM_BLOCKS_ENABLED,
                        ROOT + ".Economy.ClaimBlocksEnabled"),
                maxBonus,
                purchaseCost,
                sellValue);
    }

    /** Reads {@code Claims.TransferClaim}, with Paper's defaults. */
    public synchronized @NotNull ClaimTransferSettings decodeTransfer(@NotNull String input)
            throws ClaimToolConfigException
    {
        final Object loaded;
        try
        {
            loaded = this.yaml.load(input);
        }
        catch (YAMLException exception)
        {
            throw new ClaimToolConfigException("Invalid config YAML: " + exception.getMessage(), exception);
        }
        if (loaded == null)
        {
            return ClaimTransferSettings.upstreamDefaults();
        }

        Map<String, Object> root = optionalMap(stringMap(loaded, "config root").get(ROOT), ROOT);
        Map<String, Object> claims = optionalMap(root.get(CLAIMS), ROOT + "." + CLAIMS);
        Map<String, Object> transfer = optionalMap(claims.get("TransferClaim"), ROOT + ".Claims.TransferClaim");
        Object price = transfer.get("Price");
        if (price != null && !(price instanceof Number))
        {
            throw new ClaimToolConfigException("Claims.TransferClaim.Price must be a number.");
        }
        double parsedPrice = price == null ? 0.0 : ((Number) price).doubleValue();
        if (parsedPrice < 0.0 || Double.isNaN(parsedPrice) || Double.isInfinite(parsedPrice))
        {
            throw new ClaimToolConfigException("Claims.TransferClaim.Price must not be negative.");
        }
        return new ClaimTransferSettings(
                bool(transfer.get("Enabled"), false, "Claims.TransferClaim.Enabled"),
                parsedPrice);
    }

    /**
     * Reads {@code Claims.Expiration}, {@code Claims.AutomaticNewPlayerClaimsRadius} and
     * {@code Advanced.ClaimExpirationCheckRate}, with Paper's defaults.
     */
    public synchronized @NotNull ClaimExpirationSettings decodeClaimExpiration(@NotNull String input)
            throws ClaimToolConfigException
    {
        final Object loaded;
        try
        {
            loaded = this.yaml.load(input);
        }
        catch (YAMLException exception)
        {
            throw new ClaimToolConfigException("Invalid config YAML: " + exception.getMessage(), exception);
        }
        if (loaded == null)
        {
            return ClaimExpirationSettings.upstreamDefaults();
        }

        Map<String, Object> root = optionalMap(stringMap(loaded, "config root").get(ROOT), ROOT);
        Map<String, Object> claims = optionalMap(root.get(CLAIMS), ROOT + "." + CLAIMS);
        Map<String, Object> expiration = optionalMap(claims.get("Expiration"), ROOT + ".Claims.Expiration");
        Map<String, Object> allClaims = optionalMap(
                expiration.get("AllClaims"), ROOT + ".Claims.Expiration.AllClaims");
        Map<String, Object> natureRestoration = optionalMap(
                expiration.get("AutomaticNatureRestoration"), ROOT + ".Claims.Expiration.AutomaticNatureRestoration");
        Map<String, Object> advanced = optionalMap(root.get("Advanced"), ROOT + ".Advanced");
        return new ClaimExpirationSettings(
                integer(expiration.get("ChestClaimDays"), ClaimExpirationSettings.DEFAULT_CHEST_CLAIM_DAYS,
                        "Claims.Expiration.ChestClaimDays"),
                integer(allClaims.get("DaysInactive"), ClaimExpirationSettings.DEFAULT_DAYS_INACTIVE,
                        "Claims.Expiration.AllClaims.DaysInactive"),
                integer(allClaims.get("ExceptWhenOwnerHasTotalClaimBlocks"),
                        ClaimExpirationSettings.DEFAULT_EXCEPT_TOTAL_CLAIM_BLOCKS,
                        "Claims.Expiration.AllClaims.ExceptWhenOwnerHasTotalClaimBlocks"),
                integer(allClaims.get("ExceptWhenOwnerHasBonusClaimBlocks"),
                        ClaimExpirationSettings.DEFAULT_EXCEPT_BONUS_CLAIM_BLOCKS,
                        "Claims.Expiration.AllClaims.ExceptWhenOwnerHasBonusClaimBlocks"),
                integer(claims.get("AutomaticNewPlayerClaimsRadius"),
                        ClaimExpirationSettings.DEFAULT_NEW_PLAYER_CLAIM_RADIUS,
                        "Claims.AutomaticNewPlayerClaimsRadius"),
                integer(advanced.get("ClaimExpirationCheckRate"), ClaimExpirationSettings.DEFAULT_CHECK_RATE_SECONDS,
                        "Advanced.ClaimExpirationCheckRate"),
                bool(natureRestoration.get("SurvivalWorlds"),
                        ClaimExpirationSettings.DEFAULT_AUTOMATIC_NATURE_RESTORATION_SURVIVAL_WORLDS,
                        "Claims.Expiration.AutomaticNatureRestoration.SurvivalWorlds"),
                integer(expiration.get("UnusedClaimDays"), ClaimExpirationSettings.DEFAULT_UNUSED_CLAIM_DAYS,
                        "Claims.Expiration.UnusedClaimDays"));
    }

    /** Reads {@code Claims.AllowTrappedInAdminClaims}: whether /trapped works in administrative claims. */
    public synchronized boolean decodeAllowTrappedInAdminClaims(@NotNull String input)
            throws ClaimToolConfigException
    {
        final Object loaded;
        try
        {
            loaded = this.yaml.load(input);
        }
        catch (YAMLException exception)
        {
            throw new ClaimToolConfigException("Invalid config YAML: " + exception.getMessage(), exception);
        }
        if (loaded == null)
        {
            return false;
        }

        Map<String, Object> root = optionalMap(stringMap(loaded, "config root").get(ROOT), ROOT);
        Map<String, Object> claims = optionalMap(root.get(CLAIMS), ROOT + "." + CLAIMS);
        return bool(claims.get("AllowTrappedInAdminClaims"), false, "Claims.AllowTrappedInAdminClaims");
    }

    private @NotNull Map<String, Object> readRoot(@NotNull String input) throws ClaimToolConfigException
    {
        final Object loaded;
        try
        {
            loaded = this.yaml.load(input);
        }
        catch (YAMLException exception)
        {
            throw new ClaimToolConfigException("Invalid config YAML: " + exception.getMessage(), exception);
        }
        if (loaded == null)
        {
            return Collections.emptyMap();
        }

        return optionalMap(stringMap(loaded, "config root").get(ROOT), ROOT);
    }

    synchronized @Nullable Object readClaimSetting(@NotNull String input, @NotNull String key) throws ClaimToolConfigException
    {
        return optionalMap(readRoot(input).get(CLAIMS), ROOT + "." + CLAIMS).get(key);
    }

    public synchronized @NotNull ClaimToolSettings decode(@NotNull String input) throws ClaimToolConfigException
    {
        Map<String, Object> root = readRoot(input);
        Map<String, Object> claims = optionalMap(root.get(CLAIMS), ROOT + "." + CLAIMS);
        Map<String, ClaimWorldMode> modes = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : optionalMap(claims.get(MODE), ROOT + "." + CLAIMS + "." + MODE).entrySet())
        {
            if (!(entry.getValue() instanceof String))
            {
                throw new ClaimToolConfigException(
                        "World mode for " + entry.getKey() + " must be Survival, Creative, or Disabled.");
            }
            try
            {
                modes.put(entry.getKey(), ClaimWorldMode.parse((String) entry.getValue()));
            }
            catch (IllegalArgumentException exception)
            {
                throw new ClaimToolConfigException(
                        "Unknown claim mode '" + entry.getValue() + "' for world " + entry.getKey() + ".", exception);
            }
        }

        return new ClaimToolSettings(
                string(claims.get(INVESTIGATION_TOOL), ClaimToolSettings.DEFAULT_INVESTIGATION_TOOL, INVESTIGATION_TOOL),
                string(claims.get(MODIFICATION_TOOL), ClaimToolSettings.DEFAULT_MODIFICATION_TOOL, MODIFICATION_TOOL),
                integer(claims.get(MINIMUM_WIDTH), ClaimToolSettings.DEFAULT_MINIMUM_WIDTH, MINIMUM_WIDTH),
                integer(claims.get(MINIMUM_AREA), ClaimToolSettings.DEFAULT_MINIMUM_AREA, MINIMUM_AREA),
                bool(root.get(VISUALIZATION_GLOW), false, VISUALIZATION_GLOW),
                modes,
                bool(claims.get("Allow3DSubdivisions"), true, "Claims.Allow3DSubdivisions"),
                new ShapedClaimSettings(
                        bool(claims.get("AllowShapedClaims"), false, "Claims.AllowShapedClaims"),
                        bool(claims.get("AllowShapedSubClaims"), false, "Claims.AllowShapedSubClaims"),
                        integer(claims.get("ShapedMinimumWidth"), ShapedClaimSettings.DEFAULT_MINIMUM_WIDTH,
                                "Claims.ShapedMinimumWidth"),
                        integer(claims.get("ShapedMinimumArea"), ShapedClaimSettings.DEFAULT_MINIMUM_AREA,
                                "Claims.ShapedMinimumArea")),
                bool(claims.get("AllowNestedSubClaims"), false, "Claims.AllowNestedSubClaims"),
                bool(claims.get("Allow3DClaims"), false, "Claims.Allow3DClaims"),
                integer(claims.get("Minimum3DClaimSize"), ClaimDimensions.DEFAULT_MINIMUM_3D, "Claims.Minimum3DClaimSize"),
                bool(claims.get("AllowBasicClaims"), true, "Claims.AllowBasicClaims"),
                integer(claims.get("Maximum3DClaimHeight"), 0, "Claims.Maximum3DClaimHeight")
        );
    }

    private static @NotNull String string(@Nullable Object raw, @NotNull String defaultValue, @NotNull String field)
            throws ClaimToolConfigException
    {
        if (raw == null)
        {
            return defaultValue;
        }
        if (!(raw instanceof String) || ((String) raw).trim().isEmpty())
        {
            throw new ClaimToolConfigException(field + " must name an item.");
        }
        return ((String) raw).trim();
    }

    private static int integer(@Nullable Object raw, int defaultValue, @NotNull String field)
            throws ClaimToolConfigException
    {
        if (raw == null)
        {
            return defaultValue;
        }
        if (!(raw instanceof Integer))
        {
            throw new ClaimToolConfigException(field + " must be a whole number.");
        }
        return (Integer) raw;
    }

    private static double decimal(@Nullable Object raw, double defaultValue, @NotNull String field)
            throws ClaimToolConfigException
    {
        if (raw == null)
        {
            return defaultValue;
        }
        if (!(raw instanceof Number))
        {
            throw new ClaimToolConfigException(field + " must be a number.");
        }
        return ((Number) raw).doubleValue();
    }

    private static boolean bool(@Nullable Object raw, boolean defaultValue, @NotNull String field)
            throws ClaimToolConfigException
    {
        if (raw == null)
        {
            return defaultValue;
        }
        if (!(raw instanceof Boolean))
        {
            throw new ClaimToolConfigException(field + " must be true or false.");
        }
        return (Boolean) raw;
    }

    private static @NotNull Map<String, Object> optionalMap(@Nullable Object raw, @NotNull String context)
            throws ClaimToolConfigException
    {
        return raw == null ? Collections.<String, Object>emptyMap() : stringMap(raw, context);
    }

    private static @NotNull Map<String, Object> stringMap(@NotNull Object raw, @NotNull String context)
            throws ClaimToolConfigException
    {
        if (!(raw instanceof Map))
        {
            throw new ClaimToolConfigException(context + " must be a YAML mapping.");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet())
        {
            if (!(entry.getKey() instanceof String))
            {
                throw new ClaimToolConfigException(context + " contains a non-string key.");
            }
            result.put((String) entry.getKey(), entry.getValue());
        }
        return result;
    }
}

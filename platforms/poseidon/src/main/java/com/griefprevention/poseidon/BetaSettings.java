package com.griefprevention.poseidon;

import com.griefprevention.internal.lib.snakeyaml.LoaderOptions;
import com.griefprevention.internal.lib.snakeyaml.Yaml;
import com.griefprevention.internal.lib.snakeyaml.constructor.SafeConstructor;
import com.griefprevention.internal.lib.snakeyaml.error.YAMLException;
import com.griefprevention.legacy.LegacyKit;
import com.griefprevention.legacy.LegacyMessages;
import org.bukkit.Material;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Beta tool settings share config.yml with claim-block accounts and use Paper's message format. */
final class BetaSettings
{
    final int toolId, modificationToolId, distance, nearbyRadius, visualizationTicks;
    final LegacyMessages messages;

    static BetaSettings load(Path data) throws IOException
    {
        Files.createDirectories(data);
        Path config = data.resolve("config.yml");
        seed(config, "/beta-config.yml");
        LoaderOptions loader = new LoaderOptions();
        loader.setAllowDuplicateKeys(false);
        Yaml yaml = new Yaml(new SafeConstructor(loader));
        try (InputStream defaults = resource("/beta-config.yml"); InputStream user = Files.newInputStream(config))
        {
            Map<?, ?> base = configRoot(yaml, defaults);
            Map<?, ?> settings = configRoot(yaml, user);
            Map<?, ?> claims = section(settings.get("Claims"), "GriefPrevention.Claims");
            Map<?, ?> baseClaims = section(base.get("Claims"), "GriefPrevention.Claims");
            // Older installations have only the claim-block settings. Keep their files byte-for-byte intact.
            if (!settings.keySet().containsAll(base.keySet()) || !claims.keySet().containsAll(baseClaims.keySet()))
                seed(data.resolve("config.example.yml"), "/beta-config.yml");
            return new BetaSettings(data, overlay(base, settings), overlay(baseClaims, claims));
        }
        catch (YAMLException ex)
        {
            throw new IOException("Invalid " + config, ex);
        }
    }

    private BetaSettings(Path data, Map<?, ?> settings, Map<?, ?> claims) throws IOException
    {
        toolId = material(claims, "InvestigationTool");
        modificationToolId = material(claims, "ModificationTool");
        distance = positive(claims, "InvestigationDistance", 512);
        nearbyRadius = positive(claims, "NearbyRadius", 512);
        visualizationTicks = positive(settings, "VisualizationTicks", 12000);

        Object locale = settings.get("Locale");
        if (!(locale instanceof String)) throw new IOException("GriefPrevention.Locale must be a language code");
        messages = new LegacyMessages(data, (String) locale);
    }

    private static int material(Map<?, ?> claims, String key) throws IOException
    {
        Object item = claims.get(key);
        if (!(item instanceof String || item instanceof Integer))
            throw new IOException("Claims." + key + " must name a Beta material or item ID");
        String name = item.toString().trim().toUpperCase(Locale.ROOT);
        int id = LegacyKit.itemId(name);
        Material material = id > 0 ? Material.getMaterial(id) : Material.matchMaterial(name);
        if (material == null || material == Material.AIR)
            throw new IOException("Unknown Beta material for Claims." + key + ": " + name);
        return material.getId();
    }

    private static Map<?, ?> configRoot(Yaml yaml, InputStream file) throws IOException
    {
        Map<?, ?> root = section(yaml.load(file), "config.yml");
        return section(root.get("GriefPrevention"), "GriefPrevention");
    }

    private static Map<?, ?> overlay(Map<?, ?> defaults, Map<?, ?> values)
    {
        Map<Object, Object> merged = new HashMap<>(defaults);
        merged.putAll(values);
        return merged;
    }

    private static Map<?, ?> section(Object value, String key) throws IOException
    {
        if (value == null) return Collections.emptyMap();
        if (!(value instanceof Map)) throw new IOException("Expected a mapping at " + key);
        return (Map<?, ?>) value;
    }

    private static int positive(Map<?, ?> config, String key, int maximum) throws IOException
    {
        Object value = config.get(key);
        if (!(value instanceof Integer) || (int) value <= 0 || (int) value > maximum)
            throw new IOException(key + " must be an integer from 1 to " + maximum);
        return (int) value;
    }

    private static InputStream resource(String name) throws IOException
    {
        InputStream input = BetaSettings.class.getResourceAsStream(name);
        if (input == null) throw new IOException("Missing Beta resource " + name);
        return input;
    }

    private static void seed(Path target, String name) throws IOException
    {
        if (Files.exists(target)) return;
        try (InputStream source = resource(name))
        {
            Files.copy(source, target);
        }
    }

    String message(String key, String fallback, Object... args)
    {
        return messages.message(key, fallback, args);
    }

    static String color(String text)
    {
        return LegacyMessages.color(text);
    }
}

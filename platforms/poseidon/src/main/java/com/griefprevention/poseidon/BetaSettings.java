package com.griefprevention.poseidon;

import com.griefprevention.internal.lib.snakeyaml.LoaderOptions;
import com.griefprevention.internal.lib.snakeyaml.Yaml;
import com.griefprevention.internal.lib.snakeyaml.constructor.SafeConstructor;
import com.griefprevention.internal.lib.snakeyaml.error.YAMLException;
import org.bukkit.Material;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Beta shares data/config.yml with the claim-block accounts and Paper's server-wide message format. */
final class BetaSettings
{
    private static final Pattern ENTRY = Pattern.compile("^([ \\t]*)([\\w.-]+):(?:[ \\t]+(.*))?$");
    private static final Pattern HEX = Pattern.compile("&?#[0-9a-fA-F]{6}");
    private static final Pattern FORMAT = Pattern.compile("[&$]([0-9a-fA-Fk-oK-OrR])");

    final int toolId, distance, nearbyRadius, visualizationTicks;
    private final Map<String, String> messages = new HashMap<>();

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
        Object item = claims.get("InvestigationTool");
        if (!(item instanceof String || item instanceof Integer))
            throw new IOException("Claims.InvestigationTool must name a Beta material or item ID");
        String tool = item.toString().trim().toUpperCase(Locale.ROOT);
        Material material = Material.matchMaterial(tool);
        if (material == null || material == Material.AIR)
            throw new IOException("Unknown Beta material for Claims.InvestigationTool: " + tool);
        toolId = material.getId();
        distance = positive(claims, "InvestigationDistance", 512);
        nearbyRadius = positive(claims, "NearbyRadius", 512);
        visualizationTicks = positive(settings, "VisualizationTicks", 12000);

        Object locale = settings.get("Locale");
        if (!(locale instanceof String)) throw new IOException("GriefPrevention.Locale must be a language code");
        loadMessages(data, ((String) locale).trim().replace('-', '_'));
    }

    private void loadMessages(Path data, String locale) throws IOException
    {
        Path lang = Files.createDirectories(data.resolve("Lang"));
        String selected = "messages_" + locale + ".yml";
        try (BufferedReader index = new BufferedReader(
                new InputStreamReader(resource("/gp3d-locales.txt"), StandardCharsets.UTF_8)))
        {
            for (String name; (name = index.readLine()) != null; )
            {
                if (name.isEmpty()) continue;
                seed(lang.resolve(name), "/Lang/" + name);
                if (selected.equalsIgnoreCase(name)) selected = name;
            }
        }
        readMessages(lang.resolve("messages_en.yml"));
        if (!selected.equals("messages_en.yml") && locale.matches("[a-zA-Z0-9_]+"))
            readMessages(lang.resolve(selected));
        Path overrides = data.resolve("messages.yml");
        seed(overrides, "/beta-messages.yml");
        readMessages(overrides);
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

    // Paper's MessageFile accepts literal text after the colon, including unquoted & colors, # and ": ".
    // Those are anchors, comments and mappings to a YAML parser. A later definition wins, just as on Paper.
    private void readMessages(Path file) throws IOException
    {
        if (Files.notExists(file)) return;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        boolean inMessages = false;
        String parent = null;
        int parentIndent = 0;
        for (int i = 0; i < lines.size(); i++)
        {
            Matcher entry = ENTRY.matcher(lines.get(i));
            if (!entry.matches()) continue;
            int indent = entry.group(1).length();
            String key = entry.group(2);
            if (indent == 0)
            {
                inMessages = key.equals("Messages");
                parent = null;
                continue;
            }
            if (!inMessages) continue;
            String value = entry.group(3);
            if (value == null || value.trim().isEmpty())
            {
                parent = key;
                parentIndent = indent;
                continue;
            }
            if (parent != null && indent > parentIndent)
            {
                if (!key.equals("Text")) continue;
                key = parent;
            }
            else parent = null;
            while (i + 1 < lines.size())
            {
                String next = lines.get(i + 1);
                String trimmed = next.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || next.indexOf(trimmed) <= indent) break;
                value += " " + trimmed;
                i++;
            }
            messages.put(key, color(unquote(value.trim())));
        }
    }

    private static String unquote(String value)
    {
        if (value.length() > 1 && value.charAt(0) == value.charAt(value.length() - 1))
        {
            if (value.charAt(0) == '"')
                return value.substring(1, value.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
            if (value.charAt(0) == '\'') value = value.substring(1, value.length() - 1);
        }
        return value.replace("''", "'");
    }

    String message(String key, String fallback, Object... args)
    {
        String text = messages.get(key);
        if (text == null) text = color(fallback);
        for (int i = 0; i < args.length; i++) text = text.replace("{" + i + "}", String.valueOf(args[i]));
        return text;
    }

    static String color(String text)
    {
        // Like pre-1.16 Paper, suppress RGB codes the client cannot display.
        text = HEX.matcher(text).replaceAll("");
        return FORMAT.matcher(text).replaceAll("\u00a7$1").replace("\\n", "\n");
    }
}

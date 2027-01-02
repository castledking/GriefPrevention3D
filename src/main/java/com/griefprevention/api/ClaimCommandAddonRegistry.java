package com.griefprevention.api;

import com.griefprevention.compat.Compat;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Registry for addons that extend /claim and /aclaim completions and command execution.
 */
public final class ClaimCommandAddonRegistry {

    private static final List<ClaimCommandAddon> addons = new CopyOnWriteArrayList<>();

    private ClaimCommandAddonRegistry() {}

    /**
     * Register an addon to provide additional tab completions.
     */
    public static void register(ClaimCommandAddon addon) {
        if (addon == null) return;
        synchronized (addons) {
            if (indexOfAddon(addon) < 0) addons.add(addon);
        }
    }

    /**
     * Unregister an addon.
     */
    public static void unregister(ClaimCommandAddon addon) {
        if (addon == null) return;
        synchronized (addons) {
            int index = indexOfAddon(addon);
            if (index >= 0) addons.remove(index);
        }
    }

    // Both writers hold the same lock. Dispatch still uses a copy-on-write snapshot.
    private static int indexOfAddon(ClaimCommandAddon addon) {
        // Some legacy proxies return false even for equals(self). Preserve value
        // equality as a fallback for distinct, equivalent addon instances.
        for (int i = 0; i < addons.size(); i++) {
            if (addons.get(i) == addon) return i;
        }
        return addons.indexOf(addon);
    }

    /**
     * Get additional tab completions from all registered addons.
     * Filters by prefix and deduplicates.
     */
    public static List<String> getAdditionalTabCompletions(
            CommandSender sender,
            String rootCommand,
            String subcommand,
            String[] args,
            String prefix
    ) {
        List<String> result = new ArrayList<>();
        String lowerPrefix = (prefix != null ? prefix : "").toLowerCase(Locale.ROOT);

        for (ClaimCommandAddon addon : addons) {
            try {
                List<String> extra = addon.getTabCompletions(sender, rootCommand, subcommand, args);
                addMatching(result, extra, lowerPrefix);
            } catch (Exception e) {
                // Log but don't break other addons
                org.bukkit.Bukkit.getLogger().warning(
                        "[GriefPrevention] ClaimCommandAddon " + addon.getClass().getName() + " threw: " + e.getMessage());
            }
        }
        return result;
    }

    /**
     * Get additional subcommand completions from addons (for args.length == 0).
     */
    public static List<String> getAdditionalSubcommandCompletions(CommandSender sender, String rootCommand, String prefix) {
        List<String> result = new ArrayList<>();
        String lowerPrefix = (prefix != null ? prefix : "").toLowerCase(Locale.ROOT);

        for (ClaimCommandAddon addon : addons) {
            try {
                List<String> extra = addon.getSubcommandCompletions(sender, rootCommand);
                addMatching(result, extra, lowerPrefix);
            } catch (Exception e) {
                org.bukkit.Bukkit.getLogger().warning(
                        "[GriefPrevention] ClaimCommandAddon " + addon.getClass().getName() + " threw: " + e.getMessage());
            }
        }
        return result;
    }

    private static void addMatching(List<String> result, List<String> extra, String lowerPrefix) {
        if (extra == null) return;
        for (String value : extra) {
            if (value != null && !Compat.isBlank(value) && !result.contains(value)
                    && (lowerPrefix.isEmpty() || value.toLowerCase(Locale.ROOT).startsWith(lowerPrefix))) {
                result.add(value);
            }
        }
    }

    /** Collect help from the current registrations each time permissions or addons may have changed. */
    public static Map<String, String> getAdditionalSubcommandHelp(CommandSender sender, String rootCommand) {
        Map<String, String> result = new LinkedHashMap<>();
        for (ClaimCommandAddon addon : addons) {
            try {
                Map<String, String> rows = addon.getSubcommandHelp(sender, rootCommand);
                if (rows == null) continue; // Older dynamic proxies may return null for unknown methods.
                rows.forEach((usage, description) -> {
                    if (usage != null && !Compat.isBlank(usage) && description != null) {
                        result.putIfAbsent(usage.trim(), description);
                    }
                });
            } catch (Exception e) {
                org.bukkit.Bukkit.getLogger().warning(
                        "[GriefPrevention] ClaimCommandAddon " + addon.getClass().getName() + " threw: " + e.getMessage());
            }
        }
        return result;
    }

    /**
     * Give registered addons a chance to handle an addon-defined subcommand.
     */
    public static boolean handleAddonSubcommand(ClaimCommandContext context) {
        for (ClaimCommandAddon addon : addons) {
            try {
                if (addon.handleSubcommand(context)) {
                    return true;
                }
            } catch (Exception e) {
                org.bukkit.Bukkit.getLogger().warning(
                        "[GriefPrevention] ClaimCommandAddon " + addon.getClass().getName() + " threw: " + e.getMessage());
            }
        }
        return false;
    }
}

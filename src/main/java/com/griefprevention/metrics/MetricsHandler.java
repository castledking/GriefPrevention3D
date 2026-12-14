package com.griefprevention.metrics;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import me.ryanhamshire.GriefPrevention.ClaimsMode;
import me.ryanhamshire.GriefPrevention.DatabaseDataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;

/** Reports server-wide GP3D settings as bStats custom charts and keeps the snapshot FastStats reads. */
public final class MetricsHandler {
    private static final int PLUGIN_ID = 36062;

    private final GriefPrevention plugin;
    private final Metrics metrics;
    // Folia can collect metrics asynchronously. Read Bukkit state when refreshing, on the server thread.
    private volatile Map<String, String> values;

    public MetricsHandler(GriefPrevention plugin) {
        this.plugin = plugin;
        this.values = collect(plugin);
        this.metrics = new Metrics(plugin, PLUGIN_ID);
        for (String id : this.values.keySet()) {
            this.metrics.addCustomChart(new Metrics.SimplePie(id, () -> this.values.get(id)));
        }
    }

    public void refresh() {
        this.values = collect(this.plugin);
    }

    /** The most recently collected chart values, shared with FastStats metric suppliers. */
    public Map<String, String> values() {
        return this.values;
    }

    public void shutdown() {
        this.metrics.shutdown();
    }

    static Map<String, String> collect(GriefPrevention plugin) {
        Map<String, String> values = new LinkedHashMap<>();
        boolean usesClaims = plugin.config_claims_worldModes.values().stream().anyMatch(mode -> mode != ClaimsMode.Disabled);

        put(values, "uses_claims", usesClaims);
        put(values, "uses_pvp", plugin.getServer().getWorlds().stream().anyMatch(plugin::pvpRulesApply));
        put(values, "uses_spam", plugin.config_spam_enabled);
        put(values, "uses_siege", !plugin.config_siege_enabledWorlds.isEmpty());
        values.put("storage_mode", plugin.dataStore instanceof DatabaseDataStore ? "Database" : "Flat file");

        put(values, "fire_spreads", plugin.config_fireSpreads);
        put(values, "fire_destroys", plugin.config_fireDestroys);
        put(values, "lock_wooden_doors", plugin.config_claims_lockWoodenDoors);
        put(values, "lock_fence_gates", plugin.config_claims_lockFenceGates);
        put(values, "lock_trapdoors", plugin.config_claims_lockTrapDoors);
        put(values, "prevent_buttons_switches", plugin.config_claims_preventButtonsSwitches);
        put(values, "villager_trading_requires_trust", plugin.config_claims_villagerTradingRequiresTrust);
        put(values, "survival_nature_restoration", plugin.config_claims_survivalAutoNatureRestoration);
        put(values, "block_sky_trees", plugin.config_blockSkyTrees);
        put(values, "portals_require_build_permission", usesClaims);
        put(values, "limit_tree_growth", plugin.config_limitTreeGrowth);
        values.put("pistons_only_work_in_claims", plugin.config_pistonMovement.name().toLowerCase(Locale.ROOT).replace('_', ' '));
        put(values, "protect_horses", plugin.config_claims_protectHorses);
        values.put("claim_tool", plugin.config_claims_modificationTool.name());
        values.put("claim_inspect_tool", plugin.config_claims_investigationTool.name());
        put(values, "creatures_trample_crops", plugin.config_creaturesTrampleCrops);
        put(values, "block_surface_creeper_explosions", plugin.config_blockSurfaceCreeperExplosions);
        put(values, "block_surface_other_explosions", plugin.config_blockSurfaceOtherExplosions);
        put(values, "endermen_move_blocks", plugin.config_endermenMoveBlocks);
        put(values, "ban_spam_offenders", plugin.config_spam_banOffenders);
        put(values, "use_ban_command", plugin.config_ban_useCommand);
        put(values, "no_pvp_in_player_claims", plugin.config_pvp_noCombatInPlayerLandClaims);
        put(values, "protect_pets_pvp", plugin.config_pvp_protectPets);
        put(values, "protect_fresh_spawns_pvp", plugin.config_pvp_protectFreshSpawns);
        put(values, "lock_death_drops_pvp", plugin.config_lockDeathDropsInPvpWorlds);
        put(values, "lock_death_drops_nonpvp", plugin.config_lockDeathDropsInNonPvpWorlds);

        values.put("bukkit_impl", bukkitImplementation(plugin.getServer().getName()));
        values.put("build_version_format", plugin.getDescription().getVersion().matches("[0-9]+\\.[0-9]+\\.[0-9]+")
                ? "Release format" : "Other format");
        put(values, "uses_claims_survival", plugin.config_claims_worldModes.containsValue(ClaimsMode.Survival));
        put(values, "uses_claims_survival_req_claim", plugin.config_claims_worldModes.containsValue(ClaimsMode.SurvivalRequiringClaims));
        put(values, "uses_claims_creative", plugin.config_claims_worldModes.containsValue(ClaimsMode.Creative));
        put(values, "prevent_theft", plugin.config_claims_preventTheft);
        put(values, "prevent_portals", plugin.config_claims_preventNonPlayerCreatedPortals);
        put(values, "supply_player_manual", plugin.config_claims_supplyPlayerManual);
        values.put("manual_delivery_delay", Integer.toString(plugin.config_claims_manualDeliveryDelaySeconds));
        put(values, "uses_claimblock_economy", plugin.config_economy_claimBlocksEnabled
                && (plugin.config_economy_claimBlocksPurchaseCost > 0 || plugin.config_economy_claimBlocksSellValue > 0));
        put(values, "silverfish_break_blocks", plugin.config_silverfishBreakBlocks);
        put(values, "rabbits_eat_crops", plugin.config_rabbitsEatCrops);
        put(values, "zombies_break_doors", plugin.config_zombiesBreakDoors);
        put(values, "mob_projectiles_change_blocks", plugin.config_mobProjectilesChangeBlocks);
        put(values, "protect_creatures", plugin.config_claims_protectCreatures);
        put(values, "ender_pearls_require_accesstrust", plugin.config_claims_enderPearlsRequireAccessTrust);
        put(values, "raid_triggers_require_buildtrust", plugin.config_claims_raidTriggersRequireBuildTrust);
        put(values, "lectern_reading_requires_accesstrust", plugin.config_claims_lecternReadingRequiresAccessTrust);
        put(values, "ravagers_break_blocks", plugin.config_claims_ravagersBreakBlocks);

        put(values, "allow_3d_subdivisions", plugin.config_claims_allow3DSubdivisions);
        put(values, "allow_3d_admin_claims", plugin.config_claims_allow3DAdminClaims);
        put(values, "allow_shaped_claims", plugin.config_claims_allowShapedClaims);
        put(values, "allow_shaped_subdivisions", plugin.config_claims_allowShapedSubClaims);
        put(values, "allow_nested_subdivisions", plugin.config_claims_allowNestedSubClaims);
        put(values, "claim_selection_sessions", plugin.config_claims_useClaimSelectSessions);
        put(values, "visualization_glow", plugin.config_visualizationGlow);
        put(values, "auto_ignore_claims", plugin.config_autoIgnoreClaims);
        put(values, "claim_pvp_toggle", plugin.config_pvp_toggleCostClaimEnabled);
        put(values, "subdivision_pvp_toggle", plugin.config_pvp_toggleCostSubdivisionEnabled);
        put(values, "pvp_trust", plugin.config_claims_allowPvPTrust);
        put(values, "pve_trust", plugin.config_claims_allowPvETrust);
        put(values, "signs_require_build_trust", plugin.config_claims_signsRequireBuildTrust);
        put(values, "vehicles_require_build_trust", plugin.config_claims_vehiclesRequireBuildTrust);
        put(values, "protect_brittle_ice", plugin.config_claims_protectBrittleIce);
        return Collections.unmodifiableMap(values);
    }

    private static void put(Map<String, String> values, String id, boolean enabled) {
        values.put(id, Boolean.toString(enabled));
    }

    private static String bukkitImplementation(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "canvas": return "Canvas";
            case "folia": return "Folia";
            case "paper": return "Paper";
            case "pufferfish": return "Pufferfish";
            case "purpur": return "Purpur";
            case "spigot": return "Spigot";
            case "craftbukkit": return "CraftBukkit/Spigot";
            default: return "Other Bukkit";
        }
    }
}

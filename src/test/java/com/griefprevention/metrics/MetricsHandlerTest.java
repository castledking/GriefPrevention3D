package com.griefprevention.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import me.ryanhamshire.GriefPrevention.ClaimsMode;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PistonMode;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.Test;

class MetricsHandlerTest {
    @Test
    void reportsClaimModesAndGp3dOptionsFromTheCurrentSettings() {
        Server server = mock(Server.class);
        GriefPrevention plugin = plugin(server, "19.3.1");
        World world = mock(World.class);
        when(server.getWorlds()).thenReturn(Collections.singletonList(world));
        when(plugin.pvpRulesApply(world)).thenReturn(true);
        plugin.config_claims_worldModes.put(world, ClaimsMode.SurvivalRequiringClaims);
        plugin.config_claims_allow3DSubdivisions = true;
        plugin.config_claims_allowShapedClaims = true;
        plugin.config_economy_claimBlocksPurchaseCost = 10;

        Map<String, String> initial = MetricsHandler.collect(plugin);
        assertEquals("true", initial.get("uses_claims"));
        assertEquals("true", initial.get("uses_pvp"));
        assertEquals("false", initial.get("uses_claims_survival"));
        assertEquals("true", initial.get("uses_claims_survival_req_claim"));
        assertEquals("true", initial.get("portals_require_build_permission"));
        assertEquals("true", initial.get("allow_3d_subdivisions"));
        assertEquals("true", initial.get("allow_shaped_claims"));
        assertEquals("false", initial.get("uses_claimblock_economy"));

        plugin.config_claims_worldModes.put(world, ClaimsMode.Disabled);
        plugin.config_claims_allowShapedClaims = false;
        plugin.config_economy_claimBlocksEnabled = true;

        Map<String, String> updated = MetricsHandler.collect(plugin);
        assertEquals("false", updated.get("uses_claims"));
        assertEquals("false", updated.get("portals_require_build_permission"));
        assertEquals("false", updated.get("allow_shaped_claims"));
        assertEquals("true", updated.get("uses_claimblock_economy"));
        assertEquals(initial.keySet(), updated.keySet());
    }

    @Test
    void reportsOnlyCategoriesForUnknownServerAndBuildNames() {
        Server server = mock(Server.class);
        GriefPrevention plugin = plugin(server, "19.3.1-local-build");
        when(server.getName()).thenReturn("Custom server label");
        plugin.config_ban_commandFormat = "Private command template";

        Map<String, String> values = MetricsHandler.collect(plugin);

        assertEquals("Other Bukkit", values.get("bukkit_impl"));
        assertEquals("Other format", values.get("build_version_format"));
        assertFalse(values.containsValue("Custom server label"));
        assertFalse(values.containsValue("19.3.1-local-build"));
        assertFalse(values.containsValue("Private command template"));
    }

    private static GriefPrevention plugin(Server server, String version) {
        GriefPrevention plugin = mock(GriefPrevention.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getDescription()).thenReturn(new PluginDescriptionFile("GriefPrevention3D", version, "Example"));
        when(server.getName()).thenReturn("Paper");
        plugin.config_claims_worldModes = new java.util.concurrent.ConcurrentHashMap<>();
        plugin.config_siege_enabledWorlds = new ArrayList<>();
        plugin.config_pistonMovement = PistonMode.CLAIMS_ONLY;
        plugin.config_claims_modificationTool = Material.GOLDEN_SHOVEL;
        plugin.config_claims_investigationTool = Material.STICK;
        return plugin;
    }
}

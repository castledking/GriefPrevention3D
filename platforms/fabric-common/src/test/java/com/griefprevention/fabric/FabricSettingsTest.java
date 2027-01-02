package com.griefprevention.fabric;

import com.griefprevention.protection.PistonMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricSettingsTest
{
    private static final Logger LOGGER = LogManager.getLogger(FabricSettingsTest.class);

    @TempDir
    Path dataFolder;

    @Test
    void claimKitIsSeededAndReloadedWithoutReplacingCustomDisabledOrInvalidLists() throws Exception
    {
        Path config = dataFolder.resolve("config.yml");
        Files.writeString(config, "GriefPrevention:\n  Claims:\n    InitialBlocks: 1234\n");
        FabricDataFolder.ensureDefaults(dataFolder, LOGGER);
        FabricSettings settings = new FabricSettings(dataFolder, LOGGER);
        assertTrue(Files.readString(config).contains("ClaimKit:\n      - 'GOLDEN_SHOVEL 1'\n      - 'STICK 1'"));
        assertEquals("GOLDEN_SHOVEL", settings.claimKit().items().get(0).name());
        assertEquals("STICK", settings.claimKit().items().get(1).name());
        assertTrue(Files.readString(config).contains("ClaimKitDelay: 86400"));
        assertEquals(86400L, settings.claimKitDelay());

        String path = "GriefPrevention:\n  Claims:\n    ClaimKit:";
        Files.writeString(config, path + "\n      - 'modid:special_tool 2'\n");
        FabricDataFolder.ensureDefaults(dataFolder, LOGGER);
        settings.reload();
        assertEquals(1, settings.claimKit().items().size());
        assertEquals("MODID:SPECIAL_TOOL", settings.claimKit().items().get(0).name());
        assertEquals(2, settings.claimKit().items().get(0).amount());

        Files.writeString(config, path + " []\n");
        FabricDataFolder.ensureDefaults(dataFolder, LOGGER);
        settings.reload();
        assertTrue(settings.claimKit().items().isEmpty());

        Files.writeString(config, path + " ['STICK 1', 'DIRT 0']\n");
        FabricDataFolder.ensureDefaults(dataFolder, LOGGER);
        settings.reload();
        assertNull(settings.claimKit());

        Files.writeString(config, path + " ['minecraft:stick 3']\n    ClaimKitDelay: -1\n");
        settings.reload();
        assertNull(settings.claimKit());

        Files.writeString(config, path + " ['minecraft:stick 3']\n    ClaimKitDelay: 0\n");
        settings.reload();
        assertEquals(3, settings.claimKit().items().get(0).amount());
        assertEquals(0L, settings.claimKitDelay());
    }

    @Test
    void combatBordersAreOptInAndReloadable() throws Exception
    {
        FabricDataFolder.ensureDefaults(dataFolder, LOGGER);
        FabricSettings settings = new FabricSettings(dataFolder, LOGGER);
        assertFalse(settings.combatBorder.enabled);
        assertTrue(settings.combatBorder.blockTeleports);
        assertTrue(settings.combatBorder.showBarrier);
        assertEquals(4, settings.combatBorder.barrierRadius);
        assertEquals(15000L, settings.combatBorder.timeoutMillis);
        assertEquals(0.6, settings.combatBorder.pushBackForce);

        Path config = dataFolder.resolve("config.yml");
        String enabled = """
                GriefPrevention:
                  PvP:
                    CombatTimeoutSeconds: 20
                    AntiBorderHopping:
                      Enabled: true
                      BlockTeleports: false
                      ShowBarrier: false
                      BarrierRadius: 6
                      PushBackForce: 0
                """;
        Files.writeString(config, enabled);
        settings.reload();
        assertTrue(settings.combatBorder.enabled);
        assertEquals(20000L, settings.combatBorder.timeoutMillis);
        assertFalse(settings.combatBorder.blockTeleports);
        assertFalse(settings.combatBorder.showBarrier);
        assertEquals(6, settings.combatBorder.barrierRadius);
        assertEquals(0.0, settings.combatBorder.pushBackForce);

        Files.writeString(config, enabled.replace("BarrierRadius: 6", "BarrierRadius: 90"));
        settings.reload();
        assertEquals(8, settings.combatBorder.barrierRadius);
        Files.writeString(config, enabled.replace("BarrierRadius: 6", "BarrierRadius: 0"));
        settings.reload();
        assertEquals(1, settings.combatBorder.barrierRadius);
        Files.writeString(config, enabled.replace("BarrierRadius: 6", ""));
        settings.reload();
        assertEquals(4, settings.combatBorder.barrierRadius);

        Files.writeString(config, enabled.replace("Seconds: 20", "Seconds: 0"));
        settings.reload();
        assertFalse(settings.combatBorder.enabled);
        Files.writeString(config, enabled.replace("Force: 0", "Force: invalid"));
        settings.reload();
        assertFalse(settings.combatBorder.enabled);
    }

    @Test
    void blockPlaceClimbingProtectionIsOptInAndReloadable() throws Exception
    {
        FabricDataFolder.ensureDefaults(this.dataFolder, LOGGER);
        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);
        assertFalse(settings.preventBlockPlaceClimbing());
        Path config = this.dataFolder.resolve("config.yml");
        Files.writeString(config, "GriefPrevention:\n  Claims:\n    PreventBlockPlaceClimbing: true\n");
        FabricDataFolder.ensureDefaults(this.dataFolder, LOGGER);
        settings.reload();
        assertTrue(settings.preventBlockPlaceClimbing());
        Files.writeString(config, "GriefPrevention:\n  Claims:\n    PreventBlockPlaceClimbing: false\n");
        settings.reload();
        assertFalse(settings.preventBlockPlaceClimbing());
        Files.writeString(config, "GriefPrevention:\n  Claims:\n    PreventBlockPlaceClimbing: maybe\n");
        settings.reload();
        assertFalse(settings.preventBlockPlaceClimbing());
    }

    @Test
    void theSeededConfigCarriesPapersDefaults()
    {
        FabricDataFolder.ensureDefaults(this.dataFolder, LOGGER);

        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);

        assertEquals("STICK", settings.tools().investigationTool());
        assertEquals("GOLDEN_SHOVEL", settings.tools().modificationTool());
        assertEquals(5, settings.tools().minimumWidth());
        assertEquals(100, settings.tools().minimumArea());
        assertFalse(settings.tools().visualizationGlow());
        assertFalse(settings.tools().claimsEnabled("world_nether"));
        assertFalse(settings.world().fireSpreads());
        assertFalse(settings.world().fireDestroys());
        assertEquals(PistonMode.CLAIMS_ONLY, settings.world().pistonMode());
        assertTrue(settings.world().protectCreatures());
        assertTrue(settings.world().noCombatInPlayerClaims());
        assertFalse(settings.world().pvpToggleForClaims());
        assertFalse(settings.world().appliesTo("world_the_end"));
        assertTrue(settings.tools().allow3DSubdivisions());
        assertFalse(settings.tools().allow3DClaims());
        assertEquals(5, settings.tools().minimum3DClaimSize());
        assertTrue(settings.enderPearls().requireAccessTrust());
        assertTrue(settings.enderPearls().refundDenied());
        assertFalse(settings.allowTrappedInAdminClaims());
        assertTrue(settings.vehiclesRequireBuildTrust());
    }

    @Test
    void readsVehiclesRequireBuildTrust() throws Exception
    {
        Files.writeString(this.dataFolder.resolve("config.yml"), "GriefPrevention:\n  Claims:\n    VehiclesRequireBuildTrust: false\n", StandardCharsets.UTF_8);
        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);
        assertFalse(settings.vehiclesRequireBuildTrust());
    }

    @Test
    void theSeededConfigCarriesTheAutoIgnoreAndBrittleIceDefaults()
    {
        FabricDataFolder.ensureDefaults(this.dataFolder, LOGGER);

        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);

        assertFalse(settings.autoIgnoreClaimsEnabled());
        assertFalse(settings.requireIgnoreClaimsInAdminClaims());
        assertTrue(settings.protectBrittleIce());
    }

    @Test
    void readsTheAutoIgnoreAndBrittleIceSwitches() throws Exception
    {
        Files.writeString(this.dataFolder.resolve("config.yml"), "GriefPrevention:\n"
                + "  AutoIgnoreClaims: true\n"
                + "  RequireIgnoreClaimsInAdminClaims: true\n"
                + "  Claims:\n"
                + "    ProtectBrittleIce: false\n", StandardCharsets.UTF_8);

        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);

        assertTrue(settings.autoIgnoreClaimsEnabled());
        assertTrue(settings.requireIgnoreClaimsInAdminClaims());
        assertFalse(settings.protectBrittleIce());
    }

    @Test
    void readsThePearlAndTrappedSwitches() throws Exception
    {
        Files.writeString(this.dataFolder.resolve("config.yml"), "GriefPrevention:\n  Claims:\n"
                + "    EnderPearlsRequireAccessTrust: false\n"
                + "    RefundDeniedEnderPearls: false\n"
                + "    AllowTrappedInAdminClaims: true\n", StandardCharsets.UTF_8);

        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);

        assertFalse(settings.enderPearls().requireAccessTrust());
        assertFalse(settings.enderPearls().refundDenied());
        assertTrue(settings.allowTrappedInAdminClaims());
    }

    @Test
    void reloadPicksUpEditsAndABadValueFallsBackToTheDefaults() throws Exception
    {
        Path config = this.dataFolder.resolve("config.yml");
        Files.writeString(config, "GriefPrevention:\n  VisualizationGlow: true\n  FireSpreads: true\n",
                StandardCharsets.UTF_8);
        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);
        assertTrue(settings.tools().visualizationGlow());
        assertTrue(settings.world().fireSpreads());

        Files.writeString(config, "GriefPrevention:\n  VisualizationGlow: true\n  FireSpreads: maybe\n",
                StandardCharsets.UTF_8);
        settings.reload();

        // One unreadable protection value must not switch every protection off.
        assertFalse(settings.world().fireSpreads());
        assertTrue(settings.tools().visualizationGlow());
    }

    @Test
    void theSeededConfigExpiresClaimsAsPaperDoes()
    {
        FabricDataFolder.ensureDefaults(this.dataFolder, LOGGER);

        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);

        assertEquals(60, settings.expiration().daysInactive());
        assertEquals(7, settings.expiration().chestClaimDays());
        assertEquals(60, settings.expiration().checkRateSeconds());
        assertTrue(settings.expiration().enabled());
    }

    @Test
    void aBadExpirationSettingTurnsExpirationOffInsteadOfUsingDefaults() throws Exception
    {
        Files.writeString(this.dataFolder.resolve("config.yml"), "GriefPrevention:\n  Claims:\n"
                + "    Expiration:\n      AllClaims:\n        DaysInactive: sixty\n", StandardCharsets.UTF_8);

        FabricSettings settings = new FabricSettings(this.dataFolder, LOGGER);

        assertFalse(settings.expiration().enabled());
    }
}

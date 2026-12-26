package com.griefprevention.poseidon;

import com.griefprevention.claims.ClaimBlockConfigCodec;
import com.griefprevention.claims.ClaimBlockSettings;
import com.griefprevention.compat.Compat;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class BetaSettingsTest
{
    @TempDir Path data;

    @Test
    void freshInstallSeedsTheClaimEconomyAndPaperLanguages() throws Exception
    {
        BetaSettings settings = BetaSettings.load(data);
        assertEquals(280, settings.toolId);
        assertEquals(284, settings.modificationToolId);
        assertEquals(100, settings.distance);
        assertEquals(150, settings.nearbyRadius);
        assertEquals(200, settings.visualizationTicks);
        ClaimBlockSettings blocks = new ClaimBlockConfigCodec().decode(Compat.readString(data.resolve("config.yml")));
        assertEquals(100, blocks.initialBlocks());
        assertEquals(100, blocks.blocksAccruedPerHour());
        assertEquals(80000, blocks.maximumAccruedClaimBlocks());
        assertEquals(0, blocks.maximumClaimsPerPlayer());
        assertFalse(Files.exists(data.resolve("config.example.yml")));
        assertTrue(Compat.readString(data.resolve("messages.yml")).contains("Messages:"));
        assertFalse(Files.exists(data.resolve("alias.yml")));
        assertNull(BetaSettings.class.getResource("/alias.yml"));
        try (Stream<Path> files = Files.list(data.resolve("Lang")))
        {
            assertTrue(files.count() >= 15);
        }
        assertEquals("That block has been claimed by Jo.", settings.message("BlockClaimed", "", "Jo"));
        // Paper treats the colon and repeated definition in messages_en.yml as literal message text.
        assertTrue(settings.message("ShapedClaimsCutStarted", "").contains("Warning: cut means"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GOLDEN_SHOVEL", "GOLD_SPADE", "284"})
    void acceptsModernAndBetaShovelNames(String value) throws Exception
    {
        Compat.writeString(data.resolve("config.yml"), "GriefPrevention:\n  Claims:\n    ModificationTool: " + value + "\n");
        assertEquals(284, BetaSettings.load(data).modificationToolId);
    }

    @Test
    void unsupportedLocaleUsesEnglishAndNumericToolIdsAreHonored() throws Exception
    {
        Compat.writeString(data.resolve("config.yml"), "GriefPrevention:\n  Locale: xx\n"
                + "  Claims:\n    InvestigationTool: 345\n");
        BetaSettings settings = BetaSettings.load(data);
        assertEquals(Material.COMPASS.getId(), settings.toolId);
        assertEquals("No one has claimed this block.", settings.message("BlockNotClaimed", ""));
    }

    @Test
    void upgradesPreserveTheConfigAndOperatorEdits() throws Exception
    {
        String config = "# untouched\r\nGriefPrevention:\r\n  Claims:\r\n    InitialBlocks: 753\r\n"
                + "    Claim Blocks Accrued Per Hour: {Default: 67}\r\n    InvestigationDistance: 10\r\n";
        Compat.writeString(data.resolve("config.yml"), config);
        Compat.writeString(data.resolve("messages.properties"), "none=custom\n");
        BetaSettings first = BetaSettings.load(data);
        assertEquals(10, first.distance);
        assertEquals(150, first.nearbyRadius);
        Path example = data.resolve("config.example.yml");
        assertTrue(Compat.readString(example).contains("InvestigationTool: STICK"));
        Compat.writeString(example, "operator notes");
        Compat.writeString(data.resolve("Lang/messages_en.yml"), "Messages:\n  BlockClaimed: custom {0}\n");
        Compat.writeString(data.resolve("messages.yml"), "Messages:\n  BlockNotClaimed: wilderness\n");

        BetaSettings second = BetaSettings.load(data);
        assertEquals("custom Jo", second.message("BlockClaimed", "", "Jo"));
        assertEquals("wilderness", second.message("BlockNotClaimed", ""));
        assertEquals("operator notes", Compat.readString(example));
        assertEquals("none=custom\n", Compat.readString(data.resolve("messages.properties")));
        assertEquals(config, Compat.readString(data.resolve("config.yml")));
    }

    @Test
    void localeAndNamedMaterialCanBeChangedWithoutReplacingTheFile() throws Exception
    {
        Compat.writeString(data.resolve("config.yml"), "GriefPrevention:\n  Locale: pt-br\n  VisualizationTicks: 18\n"
                + "  Claims:\n    InvestigationTool: compass\n    InvestigationDistance: 512\n    NearbyRadius: 74\n");
        BetaSettings settings = BetaSettings.load(data);
        assertEquals(Material.COMPASS.getId(), settings.toolId);
        assertEquals(512, settings.distance);
        assertEquals(74, settings.nearbyRadius);
        assertEquals(18, settings.visualizationTicks);
        assertEquals("Este bloco foi protegido por Jo.", settings.message("BlockClaimed", "", "Jo"));
    }

    @Test
    void layersOverrideSelectedLanguageEnglishAndCallerFallback() throws Exception
    {
        Compat.writeString(data.resolve("config.yml"), "GriefPrevention:\n  Locale: es\n"
                + "  Claims:\n    InvestigationTool: 280\n");
        Path lang = Files.createDirectories(data.resolve("Lang"));
        Compat.writeString(lang.resolve("messages_es.yml"),
                "Messages:\n  BlockClaimed: Este bloque fue protegido por {0}.\n  BlockNotClaimed: Libre.\n");
        Compat.writeString(data.resolve("messages.yml"),
                "Messages:\n  BlockNotClaimed: &aLibre: $b{0}\\n{1}\n  MyKey:\n    Text: 'It''s {0} and {0}.'\n"
                        + "    Notes: ignored\n  Silent: ''\n  Wrapped: \"An example\n    of a wrapped line.\"\n");
        BetaSettings settings = BetaSettings.load(data);
        assertEquals(280, settings.toolId);
        assertEquals("§aLibre: §b&cJo\n2", settings.message("BlockNotClaimed", "", "&cJo", 2));
        assertEquals("Este bloque fue protegido por Jo.", settings.message("BlockClaimed", "", "Jo"));
        assertEquals("Now respecting claims.", settings.message("RespectingClaims", ""));
        assertEquals("It's 5 and 5.", settings.message("MyKey", "", 5));
        assertEquals("", settings.message("Silent", "missing"));
        assertEquals("An example of a wrapped line.", settings.message("Wrapped", ""));
        assertEquals("§eHello Jo {1}.", settings.message("Unknown", "$eHello {0} {1}.", "Jo"));
        assertEquals("§cOld client & friends", BetaSettings.color("&#c0ffee&cOld #123456client & friends"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"InvestigationTool: AIR", "InvestigationTool: mystery", "InvestigationDistance: 0",
            "InvestigationDistance: 513", "NearbyRadius: -1", "NearbyRadius: 2.5", "NearbyRadius: 513",
            "NearbyRadius: 10\n    NearbyRadius: 20", "NearbyRadius: !!java.lang.String '10'",
            "NearbyRadius: 100\n  VisualizationTicks: 12001"})
    void invalidSettingsAreRejectedWithoutRewritingConfig(String value) throws Exception
    {
        String config = "GriefPrevention:\n  Claims:\n    " + value + "\n";
        Compat.writeString(data.resolve("config.yml"), config);
        assertThrows(IOException.class, () -> BetaSettings.load(data));
        assertEquals(config, Compat.readString(data.resolve("config.yml")));
    }
}

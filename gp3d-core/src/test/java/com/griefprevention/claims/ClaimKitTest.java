package com.griefprevention.claims;

import com.griefprevention.commands.CommandAliasConfiguration;
import me.ryanhamshire.GriefPrevention.Alias;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClaimKitTest
{
    private static final String CONFIG = "GriefPrevention:\n  Claims:\n    ClaimKit: ";

    @Test
    void absentSettingGivesTwoToolsButAnEmptyListDisablesTheKit()
    {
        ClaimKit kit = ClaimKit.decode("GriefPrevention:\n  Claims:\n    MinimumArea: 25");
        assertSame(ClaimKit.defaults(), kit);
        assertEquals(2, kit.items().size());
        assertEquals("GOLDEN_SHOVEL", kit.items().get(0).name());
        assertEquals("STICK", kit.items().get(1).name());
        assertTrue(kit.items().stream().allMatch(item -> item.amount() == 1));
        assertTrue(ClaimKit.decode(CONFIG + "[]").items().isEmpty());
    }

    @Test
    void acceptsOrderedYamlItemsAndPreservesRegistryNamespaces()
    {
        List<ClaimKit.Item> items = ClaimKit.decode(CONFIG +
                "\n      - minecraft:stick 16\n      - diamond_shovel\n      - example:wand 2\n      - '284 1'").items();
        assertEquals("STICK", items.get(0).name());
        assertEquals(16, items.get(0).amount());
        assertEquals("DIAMOND_SHOVEL", items.get(1).name());
        assertEquals(1, items.get(1).amount());
        assertEquals("EXAMPLE:WAND", items.get(2).name());
        assertEquals("284", items.get(3).name());
    }

    @Test
    void rejectsTheWholeKitOnMalformedOrOversizedInput()
    {
        for (String raw : Arrays.asList("false", "stick", "{stick: 1}", "[stick, air]", "[stick, '']",
                "[stick, null]", "[stick, stick 0]", "[stick, stick -1]", "[stick, stick 65]",
                "[stick, stick 1234567890123456789]", "[stick, stick 1 extra]", "[[stick]]", "[stick, 1]"))
            assertThrows(IllegalArgumentException.class, () -> ClaimKit.decode(CONFIG + raw), raw);
        assertThrows(IllegalArgumentException.class, () -> ClaimKit.parse(Collections.nCopies(37, "stone")));
        assertThrows(IllegalArgumentException.class, () -> ClaimKit.decode(CONFIG + "[]\n    ClaimKit: [stick]"));
        assertEquals(64, ClaimKit.parse(Collections.singletonList("stone 64")).items().get(0).amount());
    }

    @Test
    void parsedKitsCannotChangeWhileBeingDelivered()
    {
        List<String> source = new ArrayList<>(ClaimKit.DEFAULT_ITEMS);
        ClaimKit kit = ClaimKit.parse(source);
        source.clear();
        assertEquals(2, kit.items().size());
        assertThrows(UnsupportedOperationException.class, () -> kit.items().clear());
        assertThrows(UnsupportedOperationException.class, () -> ClaimKit.DEFAULT_ITEMS.clear());
    }

    @Test
    void defaultsRegisterBothSpellings(@TempDir Path folder) throws Exception
    {
        Path yaml = folder.resolve("alias.yml");
        Files.write(yaml, Alias.getDefaultYaml().getBytes(StandardCharsets.UTF_8));
        CommandAliasConfiguration aliases = CommandAliasConfiguration.load(yaml, new CommandAliasConfiguration.Logger() {
            public void info(String message) {}
            public void warning(String message) { fail(message); }
            public void severe(String message) { fail(message); }
        });
        CommandAliasConfiguration.Subcommand kit = aliases.getRootCommand("claim").getSubcommand("kit");
        assertTrue(kit.isEffectivelyEnabled());
        assertEquals(Collections.singletonList("kit"), kit.getCommands());
        assertEquals(Collections.singletonList("claimkit"), kit.getStandalone());
        assertEquals("/claim kit [player]", kit.getUsage());
        CommandAliasConfiguration.Subcommand glow = aliases.getRootCommand("claim").getSubcommand("glow");
        assertTrue(glow.isEffectivelyEnabled());
        assertEquals(Collections.singletonList("glow"), glow.getCommands());
        assertEquals(Collections.singletonList("claimglow"), glow.getStandalone());
        assertEquals("griefprevention.glow", glow.getPermission());
    }
}

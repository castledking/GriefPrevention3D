package com.griefprevention.commands;

import com.griefprevention.api.ClaimCommandAddon;
import com.griefprevention.api.ClaimCommandAddonRegistry;
import com.griefprevention.api.ClaimCommandContext;
import com.griefprevention.test.ServerMocks;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.Messages;
import me.ryanhamshire.GriefPrevention.TextMode;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("null")
class UnifiedCommandAliasBehaviorTest
{
    @BeforeAll
    static void beforeAll()
    {
        Server server = ServerMocks.newServer();
        PluginManager pluginManager = mock(PluginManager.class);
        doReturn(pluginManager).when(server).getPluginManager();
        Bukkit.setServer(server);
    }

    @AfterAll
    static void afterAll()
    {
        GriefPrevention.instance = null;
        ServerMocks.unsetBukkitServer();
    }

    @Test
    void rootCommandFallbackDispatchesConfiguredSubcommand(@TempDir Path tempDir) throws Exception
    {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\n"
                        + "standalone: true\n"
                        + "commands:\n"
                        + "  claim:\n"
                        + "    enable: true\n"
                        + "    commands: [claim]\n"
                        + "    fallback: help\n"
                        + "subcommands:\n"
                        + "  claim:\n"
                        + "    create:\n"
                        + "      enable: true\n"
                        + "      commands: [create]\n"
                        + "      standalone: [createclaim]\n"
                        + "      usage: \"/claim create [radius]\"\n"
                        + "      description: Create or expand a claim centered on you.\n");
        GriefPrevention plugin = newPlugin(aliases);
        GriefPrevention.instance = plugin;
        CommandSender sender = mock(CommandSender.class);
        when(sender.getName()).thenReturn("Console");

        UnifiedClaimCommand command = new UnifiedClaimCommand(plugin);
        command.onCommand(sender, mock(Command.class), "claim", new String[0]);

        verify(sender, atLeastOnce()).sendMessage("CUSTOM claim create [radius] :: Create or expand a claim centered on you.");
        verify(plugin.dataStore, never()).createClaim(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void helpRowsUseConfiguredMessageTemplate(@TempDir Path tempDir) throws Exception
    {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\n"
                        + "standalone: true\n"
                        + "commands:\n"
                        + "  claim:\n"
                        + "    enable: true\n"
                        + "    commands: [claim]\n"
                        + "subcommands:\n"
                        + "  claim:\n"
                        + "    create:\n"
                        + "      enable: true\n"
                        + "      commands: [create]\n"
                        + "      standalone: [createclaim]\n"
                        + "      usage: \"/claim create [radius]\"\n"
                        + "      description: Create or expand a claim centered on you.\n");
        GriefPrevention plugin = newPlugin(aliases);
        GriefPrevention.instance = plugin;

        UnifiedClaimCommand command = new UnifiedClaimCommand(plugin);
        CommandSender sender = mock(CommandSender.class);
        when(sender.getName()).thenReturn("Console");

        command.onCommand(sender, mock(Command.class), "claim", new String[] { "help" });

        verify(sender, atLeastOnce()).sendMessage(org.mockito.ArgumentMatchers.contains("Page 1/"));
        verify(sender, atLeastOnce()).sendMessage("");
        verify(sender, atLeastOnce()).sendMessage("CUSTOM claim create [radius] :: Create or expand a claim centered on you.");
    }

    @Test
    void nativeClaimSuggestionsHaveHelpOnFreshAndUpgradedServers(@TempDir Path tempDir) throws Exception {
        for (String config : Arrays.asList(me.ryanhamshire.GriefPrevention.Alias.getDefaultYaml(), "enabled: true\n")) {
            GriefPrevention plugin = newPlugin(loadAliases(tempDir, config));
            GriefPrevention.instance = plugin;
            UnifiedClaimCommand handler = new UnifiedClaimCommand(plugin);
            for (String name : handler.tabCompletionSuggestions) {
                String canonical = handler.aliasToCanonical.get(name);
                CommandAliasConfiguration.Subcommand entry = handler.subcommandConfigs.get(canonical);
                assertNotNull(entry, name);
                assertNotNull(entry.getUsage(), name);
                assertNotNull(entry.getDescription(), name);
            }
        }
    }

    @Test
    void addonHelpUsesTheRootAliasAndRespectsNativeNamesAndVisibility(@TempDir Path tempDir) throws Exception {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\ncommands:\n  claim:\n    commands: [land]\nsubcommands:\n  claim:\n"
                        + "    create:\n      commands: [make]\n"
                        + "    list:\n      enable: false\n      commands: [plots]\n");
        GriefPrevention plugin = newPlugin(aliases);
        GriefPrevention.instance = plugin;
        UnifiedClaimCommand handler = new UnifiedClaimCommand(plugin);
        CommandSender sender = mock(CommandSender.class);
        CommandSender other = mock(CommandSender.class);
        ClaimCommandAddon addon = mock(ClaimCommandAddon.class);
        Map<String, String> help = new LinkedHashMap<>();
        help.put("color <color|reset>", "Change the map color.");
        for (String duplicate : Arrays.asList("COLOR", "make", "create", "list", "PLOTS")) {
            help.put(duplicate, "Should not be displayed");
        }
        when(addon.getSubcommandHelp(sender, "claim")).thenReturn(help);
        when(addon.getSubcommandHelp(other, "claim")).thenReturn(null);
        ClaimCommandAddonRegistry.register(addon);
        try {
            handler.sendHelpMessage(sender, new String[0]);
            handler.sendHelpMessage(other, new String[0]);
            verify(sender).sendMessage("CUSTOM land color <color|reset> :: Change the map color.");
            verify(sender, never()).sendMessage(org.mockito.ArgumentMatchers.contains("Should not be displayed"));
            verify(other, never()).sendMessage(org.mockito.ArgumentMatchers.contains("land color"));
        } finally {
            ClaimCommandAddonRegistry.unregister(addon);
        }
        handler.sendHelpMessage(sender, new String[0]);
        verify(sender).sendMessage(org.mockito.ArgumentMatchers.contains("land color"));
    }

    @Test
    void fallbackValueIsLoadedFromAliasConfiguration(@TempDir Path tempDir) throws Exception
    {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\n"
                        + "commands:\n"
                        + "  claim:\n"
                        + "    enable: true\n"
                        + "    commands: [terreno]\n"
                        + "    fallback: 'help 2'\n");

        assertEquals("help 2", aliases.getRootCommand("claim").getFallback());
    }

    @Test
    void colorOnlyMessagesAreSuppressed()
    {
        Player sender = mock(Player.class);

        GriefPrevention.sendMessage(sender, TextMode.Info, "\u00A7b", 0);

        verify(sender, never()).sendMessage(anyString());
        assertTrue(!GriefPrevention.hasVisibleMessageContent(""));
        assertTrue(!GriefPrevention.hasVisibleMessageContent("\u00A7c\n"));
    }

    @Test
    void addingPermissionTrustDefaultsPreservesCustomizedAliases(@TempDir Path tempDir) throws Exception
    {
        // Write a user YAML that customizes the claim command alias
        CommandAliasConfiguration loaded = loadAliases(tempDir,
                "enabled: true\n"
                        + "standalone: true\n"
                        + "commands:\n"
                        + "  claim:\n"
                        + "    enable: true\n"
                        + "    commands: [land]\n"
                        + "subcommands:\n"
                        + "  claim:\n"
                        + "    trust:\n"
                        + "      enable: true\n"
                        + "      commands: [allow]\n"
                        + "      standalone: [allow]\n"
        );

        // Verify user-customized root command alias is preserved
        CommandAliasConfiguration.RootCommand claimCmd = loaded.getRootCommand("claim");
        assertNotNull(claimCmd);
        assertEquals(java.util.Collections.singletonList("land"), claimCmd.getCommands());

        // Verify trust subcommand alias is preserved (find by key, not index, since defaults add many subcommands)
        CommandAliasConfiguration.Subcommand trustSub = claimCmd.getSubcommand("trust");
        assertNotNull(trustSub);
        assertEquals(java.util.Collections.singletonList("allow"), trustSub.getCommands());
    }

    @Test
    void disabledAliasSystemSkipsUnifiedSubcommandAndStandaloneRegistration(@TempDir Path tempDir) throws Exception
    {
        CommandAliasConfiguration aliases = loadAliases(tempDir, "enabled: false\n");
        GriefPrevention plugin = mock(GriefPrevention.class);
        PluginCommand claimPluginCommand = mock(PluginCommand.class);
        PluginCommand trustPluginCommand = mock(PluginCommand.class);
        when(plugin.getCommandAliases()).thenReturn(aliases);
        when(plugin.getCommand("claim")).thenReturn(claimPluginCommand);
        when(plugin.getCommand("trust")).thenReturn(trustPluginCommand);
        when(plugin.getLogger()).thenReturn(mock(Logger.class));

        UnifiedClaimCommand command = new UnifiedClaimCommand(plugin);
        CommandSender sender = mock(CommandSender.class);

        verify(claimPluginCommand, never()).setExecutor(any());
        verify(trustPluginCommand, never()).setExecutor(any());
        assertEquals(
                Collections.emptyList(),
                command.onTabComplete(sender, mock(Command.class), "claim", new String[] { "" })
        );
    }

    @Test
    void disabledSubcommandSkipsStandaloneRegistration(@TempDir Path tempDir) throws Exception
    {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\n"
                        + "standalone: true\n"
                        + "subcommands:\n"
                        + "  claim:\n"
                        + "    list:\n"
                        + "      enable: false\n"
                        + "      commands: [list]\n"
                        + "      standalone: [claimslist]\n");
        GriefPrevention plugin = mock(GriefPrevention.class);
        PluginCommand claimPluginCommand = mock(PluginCommand.class);
        PluginCommand claimsListPluginCommand = mock(PluginCommand.class);
        when(plugin.getCommandAliases()).thenReturn(aliases);
        when(plugin.getCommand(anyString())).thenAnswer(invocation -> {
            String name = invocation.getArgument(0);
            if ("claim".equals(name)) return claimPluginCommand;
            if ("claimslist".equals(name)) return claimsListPluginCommand;
            return mock(PluginCommand.class);
        });
        when(plugin.getLogger()).thenReturn(mock(Logger.class));

        UnifiedClaimCommand command = new UnifiedClaimCommand(plugin);
        CommandSender sender = mock(CommandSender.class);

        verify(claimsListPluginCommand, never()).setExecutor(any());
        assertTrue(!command.onTabComplete(sender, mock(Command.class), "claim", new String[] { "" }).contains("list"));
    }

    @Test
    void translatedClaimKitStillRequiresItsOwnPermission(@TempDir Path tempDir) throws Exception
    {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\nsubcommands:\n  claim:\n    kit:\n      enable: true\n"
                        + "      commands: [tools]\n      standalone: [claimtools]\n");
        GriefPrevention plugin = newPlugin(aliases);
        GriefPrevention.instance = plugin;
        Player player = mock(Player.class);
        when(player.hasPermission("griefprevention.claims")).thenReturn(true);
        doCallRealMethod().when(plugin).handleClaimKitCommand(any(), any(String[].class));

        UnifiedClaimCommand command = new UnifiedClaimCommand(plugin);
        assertTrue(command.onCommand(player, mock(Command.class), "claim", new String[] { "tools" }));
        verify(player).hasPermission("griefprevention.claimkit");
        verify(plugin.dataStore).getMessage(player, Messages.NoPermissionForCommand);
        verify(player, never()).getInventory();
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "classic", "radius", "create", "translated", "fallback"})
    @SuppressWarnings("deprecation")
    void deniedCreationStopsBeforeWorldAndClaimLookup(String route, @TempDir Path tempDir) throws Exception
    {
        String fallback = "fallback".equals(route) ? "make 5" : "";
        GriefPrevention plugin = newPlugin(loadAliases(tempDir,
                "enabled: true\nstandalone: false\ncommands:\n  claim:\n    commands: [claim, land]\n"
                        + "    fallback: '" + fallback + "'\nsubcommands:\n  claim:\n    create:\n      commands: [make]\n"));
        GriefPrevention.instance = plugin;
        Player player = mock(Player.class);
        when(player.hasPermission("griefprevention.claims")).thenReturn(true);
        when(player.hasPermission("griefprevention.createclaims.toolbypass")).thenReturn(true);
        Command command = mock(Command.class);
        if ("classic".equals(route) || "radius".equals(route))
        {
            String[] args = "radius".equals(route) ? new String[]{"5"} : new String[0];
            assertTrue(new ClaimCommand(plugin).onCommand(player, command, "claim", args));
        }
        else
        {
            String[] args = "translated".equals(route) ? new String[]{"make", "5"}
                    : "create".equals(route) ? new String[]{"create"} : new String[0];
            assertTrue(new UnifiedClaimCommand(plugin).onCommand(player, command, "land", args));
        }
        verify(player).hasPermission("griefprevention.createclaims");
        verify(plugin.dataStore).getMessage(player, Messages.NoPermissionForCommand);
        verify(player, never()).getWorld();
        verify(plugin.dataStore, never()).getPlayerData(any(java.util.UUID.class));
    }

    @Test
    void translatedCreationOnlySuggestsRadiiWithCreatePermission(@TempDir Path tempDir) throws Exception
    {
        GriefPrevention plugin = newPlugin(loadAliases(tempDir,
                "enabled: true\nsubcommands:\n  claim:\n    create:\n      commands: [make]\n"));
        GriefPrevention.instance = plugin;
        Player player = mock(Player.class);
        when(player.hasPermission("griefprevention.claims")).thenReturn(true);
        Command command = mock(Command.class);
        UnifiedClaimCommand handler = new UnifiedClaimCommand(plugin);
        String[] args = {"make", ""};
        assertTrue(handler.onTabComplete(player, command, "claim", args).isEmpty());
        when(player.hasPermission("griefprevention.createclaims")).thenReturn(true);
        assertTrue(handler.onTabComplete(player, command, "claim", args).contains("5"));
    }

    @Test
    void translatedKitRequiresOthersBeforeLookupEvenWithBypass(@TempDir Path tempDir) throws Exception
    {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\nsubcommands:\n  claim:\n    kit:\n      commands: [tools]\n      standalone: [claimtools]\n");
        GriefPrevention plugin = newPlugin(aliases);
        GriefPrevention.instance = plugin;
        Player player = mock(Player.class);
        when(player.hasPermission("griefprevention.claims")).thenReturn(true);
        when(player.hasPermission("griefprevention.claimkit")).thenReturn(true);
        when(player.hasPermission("griefprevention.claimkit.bypass")).thenReturn(true);
        doCallRealMethod().when(plugin).handleClaimKitCommand(any(), any(String[].class));
        UnifiedClaimCommand handler = new UnifiedClaimCommand(plugin);
        Command label = mock(Command.class);
        assertTrue(handler.onCommand(player, label, "claim", new String[]{"tools", "Guest"}));
        verify(player).hasPermission("griefprevention.claimkit.others");
        verify(plugin.dataStore).getMessage(player, Messages.NoPermissionForCommand);
        assertTrue(handler.onTabComplete(player, label, "claim", new String[]{"tools", "G"}).isEmpty());
    }

    @Test
    void advertisedAddonSubcommandsReceiveArgumentTailsOnBothRoots() {
        GriefPrevention plugin = newPlugin(CommandAliasConfiguration.empty());
        Player player = mock(Player.class);
        Claim selected = mock(Claim.class);
        when(plugin.getSelectedOrCurrentClaim(player, false)).thenReturn(selected);
        Command label = mock(Command.class);
        ClaimCommandAddon addon = mock(ClaimCommandAddon.class);
        ClaimCommandAddonRegistry.register(addon);
        try {
            for (String root : Arrays.asList("claim", "aclaim")) {
                UnifiedCommandHandler handler = root.equals("claim")
                        ? new UnifiedClaimCommand(plugin) : new UnifiedAdminClaimCommand(plugin);
                when(addon.getSubcommandCompletions(player, root)).thenReturn(Collections.singletonList("Snapshot"));
                when(addon.getTabCompletions(eq(player), eq(root), eq("snapshot"), any(String[].class)))
                        .thenReturn(Arrays.asList("list", null, "", "LIST", "remove", "create"));
                assertEquals(Collections.singletonList("Snapshot"),
                        handler.onTabComplete(player, label, "renamed", new String[]{"snap"}));
                assertEquals(Collections.singletonList("list"),
                        handler.onTabComplete(player, label, "renamed", new String[]{"SNAPSHOT", "Li"}));
                assertEquals(Arrays.asList("create", "list", "remove"),
                        handler.onTabComplete(player, label, "renamed", new String[]{"snapshot", "CaseSensitive", ""}));
                verify(addon).getTabCompletions(player, root, "snapshot", new String[]{"CaseSensitive", ""});
                assertTrue(handler.onTabComplete(player, label, "renamed", new String[]{"snap", ""}).isEmpty());

                when(addon.handleSubcommand(any())).thenAnswer(invocation -> {
                    ClaimCommandContext context = invocation.getArgument(0);
                    assertSame(selected, context.getSelectedOrCurrentClaim());
                    assertEquals(root, context.getRootCommand());
                    assertEquals("snapshot", context.getSubcommand());
                    assertArrayEquals(new String[]{"CaseSensitive"}, context.getArgs());
                    return true;
                });
                assertTrue(handler.onCommand(player, label, "renamed", new String[]{"Snapshot", "CaseSensitive"}));
                verify(addon).handleSubcommand(any());
                verify(addon, never()).getTabCompletions(eq(player), eq(root), eq("snap"), any());
                org.mockito.Mockito.reset(addon);
            }
        } finally {
            ClaimCommandAddonRegistry.unregister(addon);
        }
    }

    @Test
    void addonSuggestionsRespectDisabledNamesAndNativeHandlers(@TempDir Path tempDir) throws Exception {
        CommandAliasConfiguration aliases = loadAliases(tempDir,
                "enabled: true\nstandalone: false\nsubcommands:\n  claim:\n"
                        + "    list:\n      enable: false\n      commands: [plots]\n"
                        + "    create:\n      commands: [make]\n");
        GriefPrevention plugin = newPlugin(aliases);
        GriefPrevention.instance = plugin;
        UnifiedClaimCommand handler = new UnifiedClaimCommand(plugin);
        Player sender = mock(Player.class);
        Command label = mock(Command.class);
        ClaimCommandAddon addon = mock(ClaimCommandAddon.class);
        when(addon.getSubcommandCompletions(sender, "claim")).thenReturn(Arrays.asList("list", "plots", "make"));
        when(addon.getTabCompletions(eq(sender), eq("claim"), anyString(), any(String[].class)))
                .thenReturn(Collections.singletonList("extra"));
        ClaimCommandAddonRegistry.register(addon);
        try {
            for (String name : Arrays.asList("list", "plots")) {
                assertTrue(!handler.onTabComplete(sender, label, "claim", new String[]{name}).contains(name));
                assertTrue(handler.onTabComplete(sender, label, "claim", new String[]{name, ""}).isEmpty());
            }
            assertTrue(handler.onTabComplete(sender, label, "claim", new String[]{"make", "ex"}).contains("extra"));
            verify(addon).getTabCompletions(sender, "claim", "create", new String[]{"ex"});
            assertTrue(handler.onCommand(sender, label, "claim", new String[]{"make"}));
            verify(addon, never()).handleSubcommand(any());
        } finally {
            ClaimCommandAddonRegistry.unregister(addon);
        }
    }

    @Test
    void olderModeDefaultsPickUpVolumeShortcutsButCustomListsStayIntact(@TempDir Path tempDir) throws Exception
    {
        String yaml = "subcommands:\n  claim:\n    mode:\n      standalone: %s\n"
                + "      arguments:\n        mode:\n          options:\n            basic: [basic, land]\n";
        CommandAliasConfiguration.Subcommand mode = loadAliases(tempDir,
                String.format(yaml, "[basicclaims, shapedclaims, shapedclaim]")).getRootCommand("claim").getSubcommand("mode");
        assertTrue(mode.getStandalone().containsAll(Arrays.asList("3dbasicclaims", "3dclaims", "basicclaims3d", "3dc")));
        assertArrayEquals(new String[]{"basic"}, mode.translate(new String[]{"land"}));
        assertTrue(loadAliases(tempDir, String.format(yaml, "[]")).getRootCommand("claim")
                .getSubcommand("mode").getStandalone().isEmpty());
        assertEquals(Collections.singletonList("myclaims"), loadAliases(tempDir, String.format(yaml, "[myclaims]"))
                .getRootCommand("claim").getSubcommand("mode").getStandalone());
    }

    private static CommandAliasConfiguration loadAliases(Path tempDir, String yaml) throws Exception
    {
        Path file = tempDir.resolve("alias.yml");
        Files.write(file, yaml.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        return CommandAliasConfiguration.load(file, new CommandAliasConfiguration.Logger() {
            @Override public void info(String msg) {}
            @Override public void warning(String msg) {}
            @Override public void severe(String msg) {}
        });
    }

    private static GriefPrevention newPlugin(CommandAliasConfiguration aliases)
    {
        GriefPrevention plugin = mock(GriefPrevention.class);
        DataStore dataStore = mock(DataStore.class);
        plugin.dataStore = dataStore;
        when(plugin.getCommandAliases()).thenReturn(aliases);
        when(plugin.getCommand(anyString())).thenReturn(mock(PluginCommand.class));
        Logger logger = mock(Logger.class);
        when(plugin.getLogger()).thenReturn(logger);

        doAnswer(invocation -> {
            Messages message = invocation.getArgument(0);
            Object[] args = invocation.getArguments();
            // Handle varargs - skip the first argument (Messages enum) and process the rest as strings
            if (message == Messages.ClaimHelpEntry && args.length >= 3) {
                String command = args[1] != null ? args[1].toString().replaceAll("\u00A7.", "") : "";
                String description = args[2] != null ? args[2].toString().replaceAll("\u00A7.", "") : "";
                return "CUSTOM " + command + " :: " + description;
            }
            if (message == Messages.ClaimHelpHeader) {
                return "\u00a76Available /claim commands (Page 1/1):";
            }
            if (message == Messages.ClaimHelpLegend || message == Messages.ClaimHelpPagination) {
                return "";
            }
            return message.name();
        }).when(dataStore).getMessage(org.mockito.ArgumentMatchers.any(Messages.class), org.mockito.ArgumentMatchers.any(String.class), org.mockito.ArgumentMatchers.any(String.class));

        return plugin;
    }
}

package com.griefprevention.commands;

import com.griefprevention.test.ServerMocks;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import me.ryanhamshire.GriefPrevention.AutoExtendClaimTask;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.Messages;
import me.ryanhamshire.GriefPrevention.CreateClaimResult;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.ShovelMode;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Vector;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("null")
class UnifiedClaimCommandCreateTest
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
    void createSubcommandUsesExactTenByTenBoundsForFirstClaim()
    {
        UUID playerId = UUID.fromString("1f4d8f80-40c2-4b2c-852d-6ef1b3ea11c7");

        GriefPrevention plugin = mock(GriefPrevention.class);
        plugin.config_claims_maxClaimsPerPlayer = 0;
        plugin.config_claims_automaticClaimsForNewPlayersRadius = 4;
        plugin.config_claims_minWidth = 5;
        plugin.config_claims_minArea = 100;
        plugin.config_claims_claimsExtendIntoGroundDistance = 5;

        DataStore dataStore = mock(DataStore.class);
        plugin.dataStore = dataStore;
        setClaimsList(dataStore, new ArrayList<>());
        GriefPrevention.instance = plugin;

        when(plugin.getCommandAliases()).thenReturn(CommandAliasConfiguration.empty());
        when(plugin.claimsEnabledForWorld(any(World.class))).thenReturn(true);
        when(plugin.getCommand(anyString())).thenReturn(mock(PluginCommand.class));
        when(plugin.getLogger()).thenReturn(mock(java.util.logging.Logger.class));

        World world = mock(World.class);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getHighestBlockYAt(any(Location.class))).thenReturn(70);

        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(playerId);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 100.5D, 64D, 200.5D));
        when(player.hasPermission("griefprevention.createclaims")).thenReturn(true);

        PlayerData playerData = new PlayerData();
        playerData.playerID = playerId;
        playerData.setAccruedClaimBlocks(10_000);
        playerData.setBonusClaimBlocks(0);
        when(dataStore.getPlayerData(playerId)).thenReturn(playerData);
        when(dataStore.getGroupBonusBlocks(playerId)).thenReturn(0);

        AtomicInteger capturedX1 = new AtomicInteger();
        AtomicInteger capturedX2 = new AtomicInteger();
        AtomicInteger capturedZ1 = new AtomicInteger();
        AtomicInteger capturedZ2 = new AtomicInteger();

        doAnswer(invocation -> {
            capturedX1.set(invocation.getArgument(1));
            capturedX2.set(invocation.getArgument(2));
            capturedZ1.set(invocation.getArgument(5));
            capturedZ2.set(invocation.getArgument(6));

            CreateClaimResult result = new CreateClaimResult();
            result.succeeded = false;
            result.claim = null;
            return result;
        }).when(dataStore).createClaim(
                eq(world),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt(),
                eq(playerId),
                any(),
                any(),
                eq(player));

        UnifiedClaimCommand command = new UnifiedClaimCommand(plugin);

        boolean handled = command.onCommand(player, mock(Command.class), "claim", new String[] { "create" });

        assertEquals(true, handled);
        assertEquals(96, capturedX1.get());
        assertEquals(105, capturedX2.get());
        assertEquals(196, capturedZ1.get());
        assertEquals(205, capturedZ2.get());
    }

    @ParameterizedTest
    @CsvSource({
            "classic,true,true,false", "default,true,true,true", "create,true,true,false",
            "create,false,true,false", "classic,false,false,false", "default,true,false,false"
    })
    @SuppressWarnings("deprecation")
    void onlySuccessfulCreationWithAClaimFinishesTheToolSession(
            String route, boolean succeeded, boolean hasClaim, boolean creative)
    {
        GriefPrevention plugin = mock(GriefPrevention.class);
        GriefPrevention.instance = plugin;
        DataStore store = mock(DataStore.class);
        plugin.dataStore = store;
        plugin.config_claims_automaticClaimsForNewPlayersRadius = 4;
        plugin.config_claims_minArea = 100;
        when(plugin.getCommandAliases()).thenReturn(CommandAliasConfiguration.empty());
        when(plugin.getCommand(anyString())).thenReturn(mock(PluginCommand.class));
        when(plugin.getLogger()).thenReturn(mock(java.util.logging.Logger.class));

        World original = mock(World.class);
        World destination = mock(World.class);
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getWorld()).thenReturn(original);
        when(player.getLocation()).thenReturn(new Location(original, 10, 65, 10));
        when(player.hasPermission("griefprevention.createclaims")).thenReturn(true);
        when(plugin.claimsEnabledForWorld(original)).thenReturn(true);
        when(plugin.creativeRulesApply(any(Location.class))).thenReturn(creative);
        when(original.getMaxHeight()).thenReturn(256);

        PlayerData data = mock(PlayerData.class);
        when(store.getPlayerData(id)).thenReturn(data);
        when(data.getClaims()).thenReturn(new Vector<>());
        when(data.getRemainingClaimBlocks()).thenReturn(1000);
        Claim previous = mock(Claim.class);
        Location anchor = player.getLocation();
        data.claimResizing = previous;
        data.lastShovelLocation = anchor;

        CreateClaimResult result = new CreateClaimResult();
        result.succeeded = succeeded;
        result.claim = hasClaim ? mock(Claim.class) : null;
        doAnswer(invocation -> {
            // An addon can move the player during ClaimCreatedEvent.
            when(player.getWorld()).thenReturn(destination);
            when(player.getLocation()).thenReturn(new Location(destination, 0, 70, 0));
            return result;
        }).when(store).createClaim(eq(original), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                eq(id), isNull(), isNull(), eq(player));

        TabExecutor handler = route.equals("classic") ? new ClaimCommand(plugin) : new UnifiedClaimCommand(plugin);
        String[] args = route.equals("create") ? new String[]{"create"} : new String[0];
        List<Object> effects = new ArrayList<>();
        try (MockedStatic<GriefPrevention> messages = mockStatic(GriefPrevention.class, invocation -> {
                 if (!invocation.getMethod().getName().equals("sendMessage")) return invocation.callRealMethod();
                 effects.add(invocation.getArgument(2));
                 return null;
             });
             MockedStatic<BoundaryVisualization> markers = mockStatic(BoundaryVisualization.class, invocation -> {
                 assertSame(result.claim, invocation.getArgument(1));
                 assertSame(previous, data.claimResizing);
                 assertSame(anchor, data.lastShovelLocation);
                 effects.add(invocation.getArgument(2));
                 return null;
             });
             MockedStatic<AutoExtendClaimTask> extension = mockStatic(AutoExtendClaimTask.class, invocation -> {
                 assertEquals("scheduleAsync", invocation.getMethod().getName());
                 assertSame(result.claim, invocation.getArgument(0));
                 assertNull(data.claimResizing);
                 assertNull(data.lastShovelLocation);
                 effects.add("extend");
                 return null;
             }))
        {
            assertTrue(handler.onCommand(player, mock(Command.class), "claim", args));
        }
        if (succeeded && hasClaim)
        {
            assertEquals(Arrays.asList(Messages.CreateClaimSuccess,
                    creative ? Messages.CreativeBasicsVideo2 : Messages.SurvivalBasicsVideo2,
                    VisualizationType.CLAIM, "extend"), effects);
        }
        else
        {
            assertEquals(hasClaim ? Arrays.asList(Messages.CreateClaimFailOverlapShort, VisualizationType.CONFLICT_ZONE)
                    : Collections.singletonList(Messages.CreateClaimFailOverlapRegion), effects);
            assertSame(previous, data.claimResizing);
            assertSame(anchor, data.lastShovelLocation);
        }
    }

    private static final class Dimensions
    {
        final GriefPrevention plugin = mock(GriefPrevention.class);
        final DataStore store = mock(DataStore.class);
        final PlayerData data = mock(PlayerData.class);
        final World world = mock(World.class);
        final Player player = mock(Player.class);
        final UUID owner = UUID.randomUUID();
        final PluginCommand basic = mock(PluginCommand.class);
        final Command root = mock(Command.class);
        final UnifiedClaimCommand command;

        Dimensions()
        {
            GriefPrevention.instance = plugin;
            plugin.dataStore = store;
            plugin.config_claims_allow3DClaims = true;
            plugin.config_claims_use2DClaimBlockCostFor3DClaims = true;
            plugin.config_claims_minimum3DClaimSize = 5;
            plugin.config_claims_minWidth = 5;
            plugin.config_claims_minArea = 100;
            plugin.config_claims_claimsExtendIntoGroundDistance = 5;
            when(plugin.getCommandAliases()).thenReturn(CommandAliasConfiguration.empty());
            when(plugin.getCommand(anyString())).thenAnswer(invocation -> mock(PluginCommand.class));
            when(plugin.getCommand("basicclaims")).thenReturn(basic);
            when(plugin.getLogger()).thenReturn(mock(java.util.logging.Logger.class));
            when(plugin.claimsEnabledForWorld(world)).thenReturn(true);
            when(world.getMinHeight()).thenReturn(-64);
            when(world.getMaxHeight()).thenReturn(320);
            when(world.getHighestBlockYAt(any(Location.class))).thenReturn(70);
            when(player.getUniqueId()).thenReturn(owner);
            when(player.getWorld()).thenReturn(world);
            when(player.getLocation()).thenReturn(new Location(world, -0.5, 64.25, 10.5));
            when(player.hasPermission(anyString())).thenReturn(true);
            when(store.getPlayerData(owner)).thenReturn(data);
            when(data.getRemainingClaimBlocks()).thenReturn(120);
            // Explicit dimensions create a paid player claim even if this user is also staff.
            data.shovelMode = ShovelMode.Admin3D;
            command = new UnifiedClaimCommand(plugin);
        }

        void create(String sizes)
        {
            assertTrue(command.onCommand(player, root, "claim", ("create " + sizes).split(" ")));
        }

        void reject(String sizes, Messages reason)
        {
            List<Object> sent = new ArrayList<>();
            try (MockedStatic<GriefPrevention> ignored = mockStatic(GriefPrevention.class, invocation -> {
                if (!invocation.getMethod().getName().equals("sendMessage")) return invocation.callRealMethod();
                sent.add(invocation.getArgument(2));
                return null;
            }))
            {
                create(sizes);
            }
            assertEquals(Collections.singletonList(reason), sent);
            verify(store, never()).createClaim(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                    any(), any(), any(), any());
            verify(store, never()).createClaim(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                    any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
        }
    }

    @Test
    void twoDimensionsUseTheExactCenteredRectangleAndNormalClaimDepth()
    {
        Dimensions f = new Dimensions();
        f.plugin.config_claims_allow3DClaims = false;
        when(f.store.createClaim(f.world, -4, 3, 58, 64, 3, 17, f.owner, null, null, f.player))
                .thenReturn(new CreateClaimResult());
        f.create("8 15");
        verify(f.store).createClaim(f.world, -4, 3, 58, 64, 3, 17, f.owner, null, null, f.player);
    }

    @Test
    void requiredRectangleFitsBelowTheCeilingAndStillNeeds3DPermission()
    {
        Dimensions f = new Dimensions();
        f.plugin.config_claims_allow3DClaims = false;
        f.plugin.config_claims_require3DClaims = true;
        f.plugin.config_claims_maximum3DClaimHeight = 5;
        when(f.player.getLocation()).thenReturn(new Location(f.world, -0.5, 319, 10.5));
        when(f.player.hasPermission("griefprevention.3dclaims")).thenReturn(false);
        f.reject("5 8", Messages.NoPermissionForCommand);
        when(f.player.hasPermission("griefprevention.3dclaims")).thenReturn(true);
        f.reject("5 8 6", Messages.Maximum3DClaimHeight);
        f.reject("5 8 5", Messages.ClaimDimensionsOutOfBounds);
        when(f.store.createClaim(f.world, -3, 1, 315, 319, 7, 14, f.owner, null, null, f.player, true))
                .thenReturn(new CreateClaimResult());
        f.create("5 8");
        verify(f.store).createClaim(f.world, -3, 1, 315, 319, 7, 14, f.owner, null, null, f.player, true);
    }

    @Test
    void requiredRadiusAndDefaultClaimsUseTheThreeAxisMinimumAndBudget()
    {
        Dimensions f = new Dimensions();
        when(f.data.getClaims()).thenReturn(new Vector<>());
        f.data.shovelMode = ShovelMode.Basic;
        f.plugin.config_claims_allow3DClaims = false;
        f.plugin.config_claims_require3DClaims = true;
        f.plugin.config_claims_use2DClaimBlockCostFor3DClaims = false;
        f.reject("1", Messages.MinimumRadius);
        f.reject("2", Messages.CreateClaimInsufficientBlocks);
        f.reject("", Messages.CreateClaimInsufficientBlocks);
        f.plugin.config_claims_maximum3DClaimHeight = 4;
        f.reject("2", Messages.Maximum3DClaimHeight);
        f.reject("", Messages.Maximum3DClaimHeight);
    }

    @Test
    void volumePricingRejectsAffordableFootprintWhenTheHeightExceedsBudget()
    {
        Dimensions f = new Dimensions();
        f.plugin.config_claims_use2DClaimBlockCostFor3DClaims = false;
        when(f.data.getRemainingClaimBlocks()).thenReturn(124);
        f.reject("5 5 5", Messages.CreateClaimInsufficientBlocks);
        when(f.data.getRemainingClaimBlocks()).thenReturn(Integer.MAX_VALUE);
        f.reject("32768 32768 8", Messages.CreateClaimInsufficientBlocks);
    }

    @Test
    void heightStartsAtFeetAndCostsOnlyTheFootprintWithoutAutoExtension()
    {
        Dimensions f = new Dimensions();
        when(f.player.getLocation()).thenReturn(new Location(f.world, -0.5, -40.1, 10.5));
        when(f.data.getRemainingClaimBlocks()).thenReturn(40);
        CreateClaimResult result = new CreateClaimResult();
        result.succeeded = true;
        result.claim = mock(Claim.class);
        when(result.claim.is3D()).thenReturn(true);
        when(f.store.createClaim(f.world, -3, 1, -41, -35, 7, 14, f.owner, null, null, f.player, true))
                .thenReturn(result);
        try (MockedStatic<BoundaryVisualization> markers = mockStatic(BoundaryVisualization.class);
             MockedStatic<AutoExtendClaimTask> extension = mockStatic(AutoExtendClaimTask.class))
        {
            f.create("5 8 7");
            markers.verify(() -> BoundaryVisualization.visualizeClaim(f.player, result.claim, VisualizationType.CLAIM_3D));
            extension.verifyNoInteractions();
        }
        verify(f.store).createClaim(f.world, -3, 1, -41, -35, 7, 14, f.owner, null, null, f.player, true);
        verify(f.world, never()).getHighestBlockYAt(any(Location.class));
    }

    @ParameterizedTest
    @CsvSource({
            "4 25,NewClaimTooNarrow", "9 11,ResizeClaimInsufficientArea",
            "4 25 5,Minimum3DClaimSize", "25 4 5,Minimum3DClaimSize", "5 5 4,Minimum3DClaimSize",
            "5 5 -10,Minimum3DClaimSize", "5 5 257,ClaimDimensionsOutOfBounds",
            "5 5 2147483647,ClaimDimensionsOutOfBounds", "65536 65536 5,CreateClaimInsufficientBlocks",
            "11 11,CreateClaimInsufficientBlocks", "11 11 5,CreateClaimInsufficientBlocks",
            "5 foo 5,ClaimDimensionsUsage", "5 5 5 5,ClaimDimensionsUsage"
    })
    void rejectsInvalidDimensionsBeforeCallingStorage(String sizes, Messages reason)
    {
        new Dimensions().reject(sizes, reason);
    }

    @Test
    void featureGateAndPermissionApplyToCreationAndBothTabCompletions()
    {
        Dimensions f = new Dimensions();
        String[] mode = {"mode", "basic3"};
        String[] height = {"create", "5", "5", ""};
        assertEquals(Collections.singletonList("basic3d"), f.command.onTabComplete(f.player, f.root, "claim", mode));
        assertFalse(f.command.onTabComplete(f.player, f.root, "claim", height).isEmpty());
        f.plugin.config_claims_allow3DClaims = false;
        f.reject("5 5 5", Messages.Claims3DDisabled);
        assertTrue(f.command.onTabComplete(f.player, f.root, "claim", mode).isEmpty());
        assertTrue(f.command.onTabComplete(f.player, f.root, "claim", height).isEmpty());
        f.plugin.config_claims_allow3DClaims = true;
        when(f.player.hasPermission("griefprevention.3dclaims")).thenReturn(false);
        f.reject("5 5 5", Messages.NoPermissionForCommand);
        assertTrue(f.command.onTabComplete(f.player, f.root, "claim", mode).isEmpty());
        assertTrue(f.command.onTabComplete(f.player, f.root, "claim", height).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"3dbasicclaims", "3dclaims", "3dc", "basicclaims3d", "griefprevention3d:3dc"})
    void standaloneAliasesActivatePlayer3DMode(String alias)
    {
        Dimensions f = new Dimensions();
        ArgumentCaptor<org.bukkit.command.CommandExecutor> wrapper = ArgumentCaptor.forClass(org.bukkit.command.CommandExecutor.class);
        verify(f.basic).setExecutor(wrapper.capture());
        wrapper.getValue().onCommand(f.player, f.basic, alias, new String[0]);
        verify(f.plugin).handleModeCommand(f.player, new String[]{"basic3d"});
    }

    private static void setClaimsList(DataStore dataStore, ArrayList<?> claims)
    {
        try
        {
            Field claimsField = DataStore.class.getDeclaredField("claims");
            claimsField.setAccessible(true);
            claimsField.set(dataStore, claims);
        }
        catch (ReflectiveOperationException e)
        {
            throw new RuntimeException(e);
        }
    }
}

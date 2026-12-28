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

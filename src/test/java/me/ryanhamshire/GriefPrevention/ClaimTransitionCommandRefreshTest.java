package me.ryanhamshire.GriefPrevention;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.griefprevention.test.ServerMocks;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * GriefPrevention never filters the client command tree by claim: Bukkit sends each command by its
 * permission node alone, and subcommand and argument suggestions are asked of the server as the
 * player types. Rebuilding a player's command tree when they crossed into another claim therefore
 * changed nothing they could see, while making the server rebuild and refilter every plugin's
 * commands. Claim transitions must not trigger that rebuild; reloading alias.yml still must.
 */
@SuppressWarnings("null")
class ClaimTransitionCommandRefreshTest
{
    private static final UUID PLAYER_ID = UUID.fromString("0b5f3c2e-6a41-4c8d-9e27-3f1d8a6b4c90");
    private static final UUID OWNER_ID = UUID.fromString("7d2e9a14-3b6c-4f05-8a91-c5e0f2b7d368");

    private static Server server;

    @BeforeAll
    static void beforeAll()
    {
        server = ServerMocks.newServer();
        doReturn(mock(PluginManager.class)).when(server).getPluginManager();
        Bukkit.setServer(server);
    }

    @AfterAll
    static void afterAll()
    {
        GriefPrevention.instance = null;
        ServerMocks.unsetBukkitServer();
    }

    @Test
    void noListenerWatchesPlayerMovementForClaimChanges()
    {
        // Walking within a claim, between claims, between subdivisions or out to the wilderness
        // all arrive as PlayerMoveEvent, which fires for nearly every movement packet.
        for (Method method : PlayerEventHandler.class.getDeclaredMethods())
        {
            if (!method.isAnnotationPresent(EventHandler.class)) continue;
            for (Class<?> parameter : method.getParameterTypes())
            {
                assertNotEquals(PlayerMoveEvent.class, parameter,
                        "PlayerEventHandler#" + method.getName() + " handles PlayerMoveEvent");
            }
        }
    }

    @Test
    void teleportingBetweenClaimsNeitherRefreshesCommandsNorLooksUpClaims()
    {
        Fixture fixture = new Fixture();
        fixture.playerData.lastClaim = fixture.from;

        PlayerTeleportEvent event = fixture.teleport(fixture.at(fixture.from), fixture.at(fixture.to), TeleportCause.COMMAND);
        fixture.handler.onPlayerTeleport(event);

        assertFalse(event.isCancelled());
        verify(fixture.player, never()).updateCommands();
        verify(fixture.dataStore, never()).getPlayerData(PLAYER_ID);
        verify(fixture.dataStore, never()).getClaimAt(any(), anyBoolean(), any());
        verify(fixture.dataStore, never()).getClaimAt(any(), anyBoolean(), anyBoolean(), any());
    }

    @Test
    void teleportingFromTheWildernessIntoAClaimDoesNotRefreshCommands()
    {
        Fixture fixture = new Fixture();

        PlayerTeleportEvent event = fixture.teleport(fixture.wilderness(), fixture.at(fixture.to), TeleportCause.PLUGIN);
        fixture.handler.onPlayerTeleport(event);

        assertFalse(event.isCancelled());
        verify(fixture.player, never()).updateCommands();
    }

    @Test
    void anAllowedEnderPearlIntoAnotherClaimDoesNotRefreshCommands()
    {
        Fixture fixture = new Fixture();
        fixture.plugin.config_claims_enderPearlsRequireAccessTrust = true;
        fixture.allowAccess(fixture.to, true);

        PlayerTeleportEvent event = fixture.teleport(fixture.at(fixture.from), fixture.at(fixture.to), TeleportCause.ENDER_PEARL);
        fixture.handler.onPlayerTeleport(event);

        assertFalse(event.isCancelled());
        verify(fixture.player, never()).updateCommands();
    }

    @Test
    void aDeniedEnderPearlIsStillCancelledWithoutRefreshingCommands()
    {
        Fixture fixture = new Fixture();
        fixture.plugin.config_claims_enderPearlsRequireAccessTrust = true;
        fixture.allowAccess(fixture.to, false);

        PlayerTeleportEvent event = fixture.teleport(fixture.at(fixture.from), fixture.at(fixture.to), TeleportCause.ENDER_PEARL);
        fixture.handler.onPlayerTeleport(event);

        assertTrue(event.isCancelled());
        verify(fixture.player, never()).updateCommands();
    }

    @Test
    void reloadingAliasesStillResendsEveryOnlinePlayersCommandTree() throws Exception
    {
        GriefPrevention plugin = mock(GriefPrevention.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        GriefPrevention.instance = plugin;
        Player online = mock(Player.class);
        when(online.isOnline()).thenReturn(true);
        doReturn(Collections.singletonList(online)).when(server).getOnlinePlayers();
        doReturn(server).when(plugin).getServer();

        // reloadCommandAliases() re-registers the commands before this step; the registration
        // half needs a live command map, so only the refresh it ends with is exercised here.
        Method refresh = GriefPrevention.class.getDeclaredMethod("refreshCommandMapForAllPlayers");
        refresh.setAccessible(true);
        refresh.invoke(plugin);

        verify(online).updateCommands();
    }

    private static final class Fixture
    {
        private final GriefPrevention plugin = mock(GriefPrevention.class);
        private final DataStore dataStore = mock(DataStore.class);
        private final World world = mock(World.class);
        private final Player player = mock(Player.class);
        private final PlayerData playerData = new PlayerData();
        private final PlayerEventHandler handler;
        private final Claim from;
        private final Claim to;

        private Fixture()
        {
            when(this.dataStore.loadBannedWords()).thenReturn(Collections.emptyList());
            when(this.dataStore.getPlayerData(PLAYER_ID)).thenReturn(this.playerData);
            this.plugin.dataStore = this.dataStore;
            this.plugin.config_pvp_blockedCommands = new ArrayList<>();
            this.plugin.config_claims_commandsRequiringAccessTrust = new ArrayList<>();
            this.plugin.config_spam_monitorSlashCommands = new ArrayList<>();
            this.plugin.config_eavesdrop_whisperCommands = new ArrayList<>();
            this.plugin.config_claims_worldModes = new ConcurrentHashMap<>();
            when(this.plugin.getLogger()).thenReturn(mock(Logger.class));
            when(this.plugin.claimsEnabledForWorld(this.world)).thenReturn(true);
            GriefPrevention.instance = this.plugin;

            when(this.player.getUniqueId()).thenReturn(PLAYER_ID);
            when(this.player.getWorld()).thenReturn(this.world);

            this.from = spy(claim(0, 9, 1L));
            this.to = spy(claim(20, 29, 2L));
            when(this.dataStore.getClaimAt(any(Location.class), eq(false), any())).thenAnswer(invocation -> {
                Location location = invocation.getArgument(0);
                for (Claim candidate : new Claim[] { this.from, this.to })
                {
                    if (candidate.contains(location, true, false)) return candidate;
                }
                return null;
            });

            this.handler = new PlayerEventHandler(this.dataStore, this.plugin);
        }

        private Claim claim(int min, int max, long id)
        {
            Claim claim = new Claim(new Location(this.world, min, 0, min), new Location(this.world, max, 0, max),
                    OWNER_ID, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyList(), id);
            claim.inDataStore = true;
            return claim;
        }

        private void allowAccess(Claim claim, boolean allowed)
        {
            doReturn(allowed ? null : (java.util.function.Supplier<String>) () -> "no access trust here")
                    .when(claim).checkPermission(eq(this.player), eq(ClaimPermission.Access), any(Event.class));
        }

        private Location at(Claim claim)
        {
            return new Location(this.world, claim.getLesserBoundaryCorner().getBlockX() + 2, 64,
                    claim.getLesserBoundaryCorner().getBlockZ() + 2);
        }

        private Location wilderness()
        {
            return new Location(this.world, 100, 64, 100);
        }

        private PlayerTeleportEvent teleport(Location from, Location to, TeleportCause cause)
        {
            return new PlayerTeleportEvent(this.player, from, to, cause);
        }
    }
}

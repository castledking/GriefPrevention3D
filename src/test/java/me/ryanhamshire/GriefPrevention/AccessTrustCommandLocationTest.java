package me.ryanhamshire.GriefPrevention;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@code GriefPrevention.Claims.CommandsRequiringAccessTrust} (e.g. /sethome) must be judged by the
 * claim the player is standing in. {@link PlayerData#lastClaim} is only a lookup hint: it is also set
 * when the player inspects, builds in or interacts with other claims, and it is not kept in sync with
 * the player's movement, so trusting it as the player's location let the command through or refused
 * it on the strength of the wrong claim.
 */
@SuppressWarnings("null")
class AccessTrustCommandLocationTest
{
    private static final UUID PLAYER_ID = UUID.fromString("2c8e4b71-5d93-4a06-b1f7-9e3a6d0c5b82");
    private static final UUID OWNER_ID = UUID.fromString("e41a7f39-0c5d-4b28-96e3-7b2f1d8c4a05");

    @BeforeAll
    static void beforeAll()
    {
        Server server = ServerMocks.newServer();
        PluginManager pluginManager = mock(PluginManager.class);
        // MonitoredCommands looks up other plugins' aliases for the configured commands
        doReturn(new Plugin[0]).when(pluginManager).getPlugins();
        doReturn(pluginManager).when(server).getPluginManager();
        doReturn(Collections.emptyList()).when(server).getOnlinePlayers();
        Bukkit.setServer(server);
    }

    @AfterAll
    static void afterAll()
    {
        GriefPrevention.instance = null;
        ServerMocks.unsetBukkitServer();
    }

    @Test
    void checksTheClaimThePlayerStandsInRatherThanTheLastClaimTheyTouched()
    {
        Fixture fixture = new Fixture();
        // e.g. they just inspected their own claim from inside someone else's
        fixture.playerData.lastClaim = fixture.trusted;

        PlayerCommandPreprocessEvent event = fixture.run("/sethome", fixture.at(fixture.untrusted, 64));

        assertTrue(event.isCancelled());
        verify(fixture.player).sendMessage(org.mockito.ArgumentMatchers.contains("no access trust here"));
    }

    @Test
    void checksTheClaimBeforeAnyClaimHasBeenCached()
    {
        Fixture fixture = new Fixture();

        PlayerCommandPreprocessEvent event = fixture.run("/sethome", fixture.at(fixture.untrusted, 64));

        assertTrue(event.isCancelled());
    }

    @Test
    void doesNotApplyAnotherClaimsRulesInTheWilderness()
    {
        Fixture fixture = new Fixture();
        fixture.playerData.lastClaim = fixture.untrusted;

        PlayerCommandPreprocessEvent event = fixture.run("/sethome", new Location(fixture.world, 500, 64, 500));

        assertFalse(event.isCancelled());
    }

    @Test
    void aPlayerWithAccessTrustMayUseTheCommand()
    {
        Fixture fixture = new Fixture();
        fixture.playerData.lastClaim = fixture.untrusted;

        PlayerCommandPreprocessEvent event = fixture.run("/sethome", fixture.at(fixture.trusted, 64));

        assertFalse(event.isCancelled());
    }

    @Test
    void checksTheStacked3DSubdivisionAtThePlayersHeight()
    {
        Fixture fixture = new Fixture();
        Claim floor = fixture.subdivision3D(fixture.trusted, 60, 70, 3L);
        fixture.allowAccess(floor, false);

        PlayerCommandPreprocessEvent inside = fixture.run("/sethome", fixture.at(fixture.trusted, 65));
        PlayerCommandPreprocessEvent above = fixture.run("/sethome", fixture.at(fixture.trusted, 90));

        assertTrue(inside.isCancelled());
        assertFalse(above.isCancelled());
    }

    @Test
    void commandsThatDoNotRequireAccessTrustSkipTheClaimLookup()
    {
        Fixture fixture = new Fixture();

        PlayerCommandPreprocessEvent event = fixture.run("/spawn", fixture.at(fixture.untrusted, 64));

        assertFalse(event.isCancelled());
        verify(fixture.dataStore, never()).getClaimAt(any(), anyBoolean(), any());
    }

    private static final class Fixture
    {
        private final GriefPrevention plugin = mock(GriefPrevention.class);
        private final DataStore dataStore = mock(DataStore.class);
        private final World world = mock(World.class);
        private final Player player = mock(Player.class);
        private final PlayerData playerData = new PlayerData();
        private final List<Claim> topLevelClaims = new ArrayList<>();
        private final PlayerEventHandler handler;
        private final Claim trusted;
        private final Claim untrusted;

        private Fixture()
        {
            when(this.dataStore.loadBannedWords()).thenReturn(Collections.emptyList());
            when(this.dataStore.getPlayerData(PLAYER_ID)).thenReturn(this.playerData);
            this.plugin.dataStore = this.dataStore;
            this.plugin.config_pvp_blockedCommands = new ArrayList<>();
            this.plugin.config_claims_commandsRequiringAccessTrust = new ArrayList<>(Collections.singletonList("/sethome"));
            this.plugin.config_spam_monitorSlashCommands = new ArrayList<>();
            this.plugin.config_eavesdrop_whisperCommands = new ArrayList<>();
            when(this.plugin.getLogger()).thenReturn(mock(Logger.class));
            GriefPrevention.instance = this.plugin;

            when(this.player.getUniqueId()).thenReturn(PLAYER_ID);
            when(this.player.getName()).thenReturn("Visitor");
            when(this.player.getWorld()).thenReturn(this.world);
            when(this.player.getServer()).thenReturn(Bukkit.getServer());

            this.trusted = topLevel(0, 19, 1L);
            this.untrusted = topLevel(40, 59, 2L);
            allowAccess(this.trusted, true);
            allowAccess(this.untrusted, false);

            // DataStore resolves the top-level claim; the handler must descend into subdivisions itself.
            when(this.dataStore.getClaimAt(any(Location.class), eq(false), any())).thenAnswer(invocation -> {
                Location location = invocation.getArgument(0);
                for (Claim candidate : this.topLevelClaims)
                {
                    if (candidate.contains(location, true, false)) return candidate;
                }
                return null;
            });

            this.handler = new PlayerEventHandler(this.dataStore, this.plugin);
        }

        private Claim topLevel(int min, int max, long id)
        {
            Claim claim = spy(new Claim(new Location(this.world, min, 0, min), new Location(this.world, max, 0, max),
                    OWNER_ID, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyList(), id));
            claim.inDataStore = true;
            this.topLevelClaims.add(claim);
            return claim;
        }

        private Claim subdivision3D(Claim parent, int minY, int maxY, long id)
        {
            Location lesser = parent.getLesserBoundaryCorner();
            Claim child = spy(new Claim(
                    new Location(this.world, lesser.getBlockX(), minY, lesser.getBlockZ()),
                    new Location(this.world, lesser.getBlockX() + 9, maxY, lesser.getBlockZ() + 9),
                    OWNER_ID, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyList(), false, id, true));
            child.parent = parent;
            child.inDataStore = true;
            parent.children.add(child);
            return child;
        }

        private void allowAccess(Claim claim, boolean allowed)
        {
            Supplier<String> denial = allowed ? null : () -> "no access trust here";
            doReturn(denial).when(claim).checkPermission(eq(this.player), eq(ClaimPermission.Access), any(Event.class));
        }

        private Location at(Claim claim, int y)
        {
            Location lesser = claim.getLesserBoundaryCorner();
            return new Location(this.world, lesser.getBlockX() + 2, y, lesser.getBlockZ() + 2);
        }

        private PlayerCommandPreprocessEvent run(String message, Location location)
        {
            when(this.player.getLocation()).thenReturn(location);
            PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent(this.player, message);
            this.handler.onPlayerCommandPreprocess(event);
            return event;
        }
    }
}

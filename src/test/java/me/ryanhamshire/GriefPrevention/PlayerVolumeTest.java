package me.ryanhamshire.GriefPrevention;

import com.griefprevention.visualization.VisualizationType;
import java.util.Collections;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerVolumeTest {
    private final GriefPrevention previous = GriefPrevention.instance;
    private final GriefPrevention plugin = mock(GriefPrevention.class);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final DataStore store = mock(DataStore.class, withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach
    void setUp() {
        GriefPrevention.instance = plugin;
        plugin.dataStore = store;
        bukkit = mockStatic(Bukkit.class);
        PluginManager plugins = mock(PluginManager.class);
        bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
        when(world.getName()).thenReturn("world");
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        WorldBorder border = mock(WorldBorder.class);
        when(world.getWorldBorder()).thenReturn(border);
        when(border.isInside(any(Location.class))).thenReturn(true);
        when(plugin.getMinY(world)).thenReturn(-64);
        when(plugin.getMaxDepthForWorld(world)).thenReturn(-64);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
    }

    @AfterEach
    void tearDown() {
        GriefPrevention.instance = previous;
        bukkit.close();
    }

    private Claim floor(long id, int bottom, UUID owner) {
        Claim claim = new Claim(new Location(world, -2, bottom, -2), new Location(world, 2, bottom + 4, 2),
                owner, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false, id, true);
        store.addClaim(claim, false);
        return claim;
    }

    @Test
    void heightCapIsInclusiveAndIgnoresAdminClaimsAndSubdivisions() {
        plugin.config_claims_maximum3DClaimHeight = 64;
        assertTrue(attempt(-32, 31).succeeded);
        assertTrue(attempt(31, -32).succeeded);
        assertNotNull(attempt(32, -32).denialMessage);
        assertNotNull(attempt(-32, 32).denialMessage);
        plugin.config_claims_require3DClaims = true;
        assertTrue(store.createClaim(world, 0, 10, 0, 80, 0, 10, null, null, null, player, true, true).succeeded);
        assertTrue(store.createClaim(world, 0, 10, 0, 80, 0, 10, null, null, null, player, true, false).succeeded);
        Claim column = new Claim(new Location(world, 0, -64, 0), new Location(world, 10, 320, 10),
                player.getUniqueId(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false, 1L, false);
        store.addClaim(column, false);
        assertTrue(store.createClaim(world, 1, 5, 1, 80, 1, 5, player.getUniqueId(), column, null, player, true, true).succeeded);
    }

    @Test
    void grandfatheredColumnsAndTallVolumesCanGiveUpSpaceButCannotTakeMore() {
        UUID owner = player.getUniqueId();
        Claim column = new Claim(new Location(world, 0, -64, 0), new Location(world, 10, 320, 10),
                owner, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false, 1L, false);
        store.addClaim(column, false);
        plugin.config_claims_require3DClaims = true;
        assertSame(column, store.getClaimAt(new Location(world, 5, 250, 5), false, null));
        assertNotNull(store.createClaim(world, 15, 25, 5, 90, 0, 10, owner, null, null, player, true, false).denialMessage);
        assertTrue(store.createClaim(world, 1, 10, 5, 90, 0, 10, owner, null, 1L, player, true, false).succeeded);
        assertNotNull(store.createClaim(world, 1, 11, 5, 90, 0, 10, owner, null, 1L, player, true, false).denialMessage);
        Claim tall = new Claim(new Location(world, 20, -10, 0), new Location(world, 25, 10, 5),
                owner, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false, 2L, true);
        store.addClaim(tall, false);
        plugin.config_claims_maximum3DClaimHeight = 6;
        assertTrue(store.createClaim(world, 20, 25, -8, 8, 0, 5, owner, null, 2L, player, true, true).succeeded);
        assertNotNull(store.createClaim(world, 21, 26, -8, 8, 0, 5, owner, null, 2L, player, true, true).denialMessage);
    }

    @Test
    void chestRespectsVolumeCostAndNeverFallsBackToAColumn() {
        plugin.config_claims_require3DClaims = true;
        plugin.config_claims_minimum3DClaimSize = 5;
        plugin.config_claims_use2DClaimBlockCostFor3DClaims = false;
        when(player.hasPermission(anyString())).thenReturn(true);
        Block chest = mock(Block.class);
        when(chest.getWorld()).thenReturn(world);
        when(chest.getY()).thenReturn(319);
        PlayerData data = mock(PlayerData.class);
        when(data.getRemainingClaimBlocks()).thenReturn(125);
        DataStore claims = mock(DataStore.class);
        BlockEventHandler handler = new BlockEventHandler(claims);
        when(claims.createClaim(world, -2, 2, 315, 319, -2, 2, player.getUniqueId(), null, null, player, true))
                .thenReturn(new CreateClaimResult());
        try (MockedStatic<GriefPrevention> ignored = mockStatic(GriefPrevention.class, call ->
                call.getMethod().getName().startsWith("send") ? null : call.callRealMethod())) {
            handler.createAutomatic3DClaim(player, data, chest, 4);
            verify(claims).createClaim(world, -2, 2, 315, 319, -2, 2, player.getUniqueId(), null, null, player, true);
            when(data.getRemainingClaimBlocks()).thenReturn(124);
            handler.createAutomatic3DClaim(player, data, chest, 4);
            when(data.getRemainingClaimBlocks()).thenReturn(1000);
            plugin.config_claims_maximum3DClaimHeight = 4;
            handler.createAutomatic3DClaim(player, data, chest, 4);
            plugin.config_claims_maximum3DClaimHeight = 0;
            when(player.hasPermission("griefprevention.3dclaims")).thenReturn(false);
            handler.createAutomatic3DClaim(player, data, chest, 4);
            verifyNoMoreInteractions(claims);
        }
    }

    @Test
    void enablingVolumePricingNeverMintsBlocksThroughAutomaticBalanceRepair() {
        plugin.config_advanced_fixNegativeClaimblockAmounts = true;
        plugin.config_claims_use2DClaimBlockCostFor3DClaims = false;
        Claim claim = floor(1, -10, player.getUniqueId());
        PlayerData data = new PlayerData();
        data.playerID = player.getUniqueId();
        doReturn(0).when(store).getGroupBonusBlocks(data.playerID);
        data.setAccruedClaimBlocks(90);
        data.setBonusClaimBlocks(10);
        assertEquals(-25, data.getRemainingClaimBlocks());
        assertEquals(125, claim.getClaimBlockCost());
        assertEquals(25, claim.getArea());
        plugin.config_claims_use2DClaimBlockCostFor3DClaims = true;
        assertEquals(25, claim.getClaimBlockCost());
        assertEquals(75, data.getRemainingClaimBlocks());
        assertEquals(90, data.getAccruedClaimBlocks());
        assertEquals(10, data.getBonusClaimBlocks());
    }

    @Test
    void cachedAndHeightAgnosticToolsNeverBorrowAnotherPlayersFloor() {
        Claim low = floor(1, -10, player.getUniqueId());
        Claim high = floor(2, -4, UUID.randomUUID());
        // Existing claims still protect their exact blocks when the server turns creation off.
        plugin.config_claims_allow3DClaims = false;
        for (Claim cache : new Claim[]{null, low, high}) {
            for (boolean ignore : new boolean[]{false, true}) {
                assertSame(low, store.getClaimAt(new Location(world, 0, -5.01, 0), ignore, cache));
                assertNull(store.getClaimAt(new Location(world, 0, -5, 0), ignore, cache));
                assertSame(high, store.getClaimAt(new Location(world, 0, -4, 0), ignore, cache));
                assertNull(store.getClaimAt(new Location(world, 0, 1, 0), ignore, cache));
            }
        }
        assertEquals(VisualizationType.CLAIM_3D, VisualizationType.forClaim(low));
        assertEquals(25, low.getArea());
    }

    private CreateClaimResult attempt(int y1, int y2) {
        return store.createClaim(world, 0, 4, y1, y2, 0, 4, player.getUniqueId(), null, null, player, true, true);
    }

    @Test
    void bothCornerOrdersRespectWorldLimitsAndConfiguredDepthWithoutClipping() {
        assertTrue(attempt(-60, -64).succeeded);
        assertTrue(attempt(315, 319).succeeded);
        assertNotNull(attempt(-65, -61).denialMessage);
        assertNotNull(attempt(320, 316).denialMessage);
        when(plugin.getMinY(world)).thenReturn(-20);
        assertNotNull(attempt(-21, -16).denialMessage);
        when(plugin.getMaxDepthForWorld(world)).thenReturn(-10);
        assertNotNull(attempt(-6, -11).denialMessage);
        assertTrue(attempt(-10, -6).succeeded);
    }

    @Test
    void creativeCleanupNeverRemovesFluidsOnAnotherFloor() {
        Claim lower = floor(1, 64, player.getUniqueId());
        when(plugin.creativeRulesApply(any(Location.class))).thenReturn(true);
        when(world.getEnvironment()).thenReturn(World.Environment.NORMAL);
        when(plugin.getSeaLevel(world)).thenReturn(63);
        Block block = mock(Block.class);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(invocation -> {
            int y = invocation.getArgument(1);
            assertTrue(y >= 64 && y <= 68, "Unexpected cleanup at Y=" + y);
            return block;
        });
        when(block.getType()).thenReturn(Material.WATER);
        lower.removeSurfaceFluids(null);
        verify(block, times(125)).setType(Material.AIR);
    }
}

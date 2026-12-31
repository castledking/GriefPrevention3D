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

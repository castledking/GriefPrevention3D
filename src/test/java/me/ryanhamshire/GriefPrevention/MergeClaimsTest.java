package me.ryanhamshire.GriefPrevention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

@SuppressWarnings("null")
class MergeClaimsTest
{
    private static final UUID OWNER = UUID.fromString("24ea4d50-a943-45bf-952e-13fd50d9d1b5");
    private static final UUID OTHER_OWNER = UUID.fromString("5afb608d-5263-48df-81fc-165c41047de7");

    @Test
    void twoRectangularClaimsAlwaysProduceTheirGlobalBoundingRectangle()
    {
        OrthogonalPolygon first = OrthogonalPolygon.fromRectangle(0, 0, 4, 4);
        OrthogonalPolygon second = OrthogonalPolygon.fromRectangle(10, 8, 14, 12);

        OrthogonalPolygon merged = DataStore.buildCorridorMerge(
                first,
                1,
                new OrthogonalPoint2i(3, 2),
                second,
                3,
                new OrthogonalPoint2i(11, 10),
                null);

        assertEquals(4, merged.corners().size());
        assertEquals(0, merged.minX());
        assertEquals(0, merged.minZ());
        assertEquals(14, merged.maxX());
        assertEquals(12, merged.maxZ());
        assertEquals(195, merged.cellCount());
    }

    @Test
    void shapedClaimsKeepTheDepthWidenedManhattanRoute()
    {
        OrthogonalPolygon first = claimWithNarrowNib(0, 0);
        OrthogonalPolygon second = claimWithNarrowNib(12, 12);

        OrthogonalPolygon merged = DataStore.buildCorridorMerge(
                first,
                0,
                new OrthogonalPoint2i(1, 5),
                second,
                0,
                new OrthogonalPoint2i(13, 14),
                null);

        assertTrue(merged.corners().size() > 4);
        assertTrue(merged.containsCell(3, 10));
        assertTrue(merged.containsCell(10, 13));
        assertFalse(merged.containsCell(10, 5));
    }

    @Test
    void mergeConflictsWithAnotherClaimOwnedByTheMergingOwner()
    {
        Claim first = claim(1L, OWNER, 0, 0, 2, 2);
        Claim second = claim(2L, OWNER, 8, 8, 10, 10);
        Claim ownersOtherClaim = claim(3L, OWNER, 4, 4, 5, 5);

        List<Claim> conflicts = DataStore.findMergeConflicts(
                OrthogonalPolygon.fromRectangle(0, 0, 10, 10),
                Arrays.asList(first, second, ownersOtherClaim),
                first,
                second);

        assertEquals(Collections.singletonList(ownersOtherClaim), conflicts);
    }

    @Test
    void mergeConflictsWithAnotherPlayersClaim()
    {
        Claim first = claim(1L, OWNER, 0, 0, 2, 2);
        Claim second = claim(2L, OWNER, 8, 8, 10, 10);
        Claim otherPlayersClaim = claim(3L, OTHER_OWNER, 4, 4, 5, 5);

        List<Claim> conflicts = DataStore.findMergeConflicts(
                OrthogonalPolygon.fromRectangle(0, 0, 10, 10),
                Arrays.asList(first, second, otherPlayersClaim),
                first,
                second);

        assertEquals(Collections.singletonList(otherPlayersClaim), conflicts);
    }

    @Test
    void populatedAreaWithoutOverlapDoesNotBlockMerge()
    {
        Claim first = claim(1L, OWNER, 0, 0, 2, 2);
        Claim second = claim(2L, OWNER, 8, 8, 10, 10);
        Claim ownersNearbyClaim = claim(3L, OWNER, 12, 0, 14, 2);
        Claim otherNearbyClaim = claim(4L, OTHER_OWNER, -4, 5, -2, 7);

        List<Claim> conflicts = DataStore.findMergeConflicts(
                OrthogonalPolygon.fromRectangle(0, 0, 10, 10),
                Arrays.asList(first, second, ownersNearbyClaim, otherNearbyClaim),
                first,
                second);

        assertTrue(conflicts.isEmpty());
    }

    @Test
    void conflictScanCoversTheEntireProposedMergeInsteadOfOnlyTheFirstClaim()
    {
        World world = mock(World.class);
        Claim first = claim(1L, OWNER, 0, 0, 2, 2);
        Claim farClaim = claim(2L, OTHER_OWNER, 80, 80, 82, 82);
        putInWorld(first, world);
        putInWorld(farClaim, world);

        DataStore dataStore = mock(DataStore.class, CALLS_REAL_METHODS);
        dataStore.chunksToClaimsMap = new ConcurrentHashMap<>();
        dataStore.chunksToClaimsMap.put(
                DataStore.getChunkHash(0, 0),
                new ArrayList<>(Collections.singletonList(first)));
        dataStore.chunksToClaimsMap.put(
                DataStore.getChunkHash(5, 5),
                new ArrayList<>(Collections.singletonList(farClaim)));

        Set<Claim> candidates = dataStore.getClaimsUnder(
                world,
                OrthogonalPolygon.fromRectangle(0, 0, 82, 82));

        assertEquals(2, candidates.size());
        assertTrue(candidates.contains(first));
        assertTrue(candidates.contains(farClaim));
    }

    @Test
    void crossingClaimBlocksShapedCorridorEvenWhenNoCornersAreContained()
    {
        Claim first = claim(1L, OWNER, 4, 0, 6, 2);
        Claim second = claim(2L, OWNER, 4, 8, 6, 10);
        Claim crossingClaim = claim(3L, OTHER_OWNER, 0, 4, 10, 6);

        List<Claim> conflicts = DataStore.findMergeConflicts(
                OrthogonalPolygon.fromRectangle(4, 0, 6, 10),
                Arrays.asList(first, second, crossingClaim),
                first,
                second);

        assertEquals(Collections.singletonList(crossingClaim), conflicts);
    }

    @Test
    void commandDoesNotMergeASecondClaimThePlayerCannotEdit()
    {
        UUID playerId = UUID.fromString("78818b81-ae63-4fbb-bb1a-24dfcaa69b19");
        Player player = mock(Player.class);
        Location location = new Location(null, 5, 0, 5);
        when(player.getUniqueId()).thenReturn(playerId);
        when(player.getLocation()).thenReturn(location);

        Claim first = mock(Claim.class);
        Claim second = mock(Claim.class);
        when(first.getID()).thenReturn(1L);
        when(second.getID()).thenReturn(2L);
        when(second.checkPermission(player, ClaimPermission.Edit, null))
                .thenReturn(() -> "You cannot edit this claim.");

        PlayerData playerData = new PlayerData();
        playerData.shovelMode = ShovelMode.Merge;
        playerData.claimMerging = first;

        DataStore dataStore = mock(DataStore.class);
        when(dataStore.getPlayerData(playerId)).thenReturn(playerData);
        when(dataStore.getClaimAt(location, false, null)).thenReturn(second);

        GriefPrevention plugin = mock(GriefPrevention.class, CALLS_REAL_METHODS);
        plugin.dataStore = dataStore;

        assertTrue(plugin.handleMergeClaimsCommand(player));

        verify(dataStore, never()).mergeClaims(player, playerData, first, second, null);
        verify(player).sendMessage("§cYou cannot edit this claim.");
    }

    @Test
    void commandTreatsFourCornerShapedMetadataAsARectangle()
    {
        UUID playerId = UUID.fromString("669118fd-b56f-4cad-901e-aaa827cd78e2");
        Player player = mock(Player.class);
        Location location = new Location(null, 5, 0, 5);
        when(player.getUniqueId()).thenReturn(playerId);
        when(player.getLocation()).thenReturn(location);

        Claim first = mock(Claim.class);
        Claim second = mock(Claim.class);
        when(first.getID()).thenReturn(1L);
        when(second.getID()).thenReturn(2L);
        when(second.isShaped()).thenReturn(true);
        when(second.getBoundaryPolygon()).thenReturn(OrthogonalPolygon.fromRectangle(4, 4, 8, 8));

        PlayerData playerData = new PlayerData();
        playerData.shovelMode = ShovelMode.Merge;
        playerData.claimMerging = first;

        DataStore dataStore = mock(DataStore.class);
        when(dataStore.getPlayerData(playerId)).thenReturn(playerData);
        when(dataStore.getClaimAt(location, false, null)).thenReturn(second);

        GriefPrevention plugin = mock(GriefPrevention.class, CALLS_REAL_METHODS);
        plugin.dataStore = dataStore;

        assertTrue(plugin.handleMergeClaimsCommand(player));

        verify(dataStore).mergeClaims(player, playerData, first, second, null);
        assertNull(playerData.mergeSecondEdgeIndex);
        assertNull(playerData.mergeSecondDepthPoint);
    }

    @Test
    void toolPromotesNestedSelectionsAndTreatsFourCornersAsRectangles()
    {
        Player player = mock(Player.class);
        Location location = new Location(null, 2, 64, 2);
        when(player.getLocation()).thenReturn(location);
        DataStore store = mock(DataStore.class);
        PlayerData data = new PlayerData();
        Claim first = mock(Claim.class);
        when(first.getID()).thenReturn(1L);
        when(first.isAdminClaim()).thenReturn(true);
        when(first.isShaped()).thenReturn(true);
        when(first.getBoundaryPolygon()).thenReturn(OrthogonalPolygon.fromRectangle(0, 0, 4, 4));
        Claim child = mock(Claim.class);
        child.parent = first;
        Claim nested = mock(Claim.class);
        nested.parent = child;
        data.lastClaim = nested;
        Claim second = mock(Claim.class);
        when(second.getID()).thenReturn(2L);
        when(second.getBoundaryPolygon()).thenReturn(OrthogonalPolygon.fromRectangle(12, 12, 16, 16));
        Set<Claim> nearby = Collections.singleton(second);
        when(store.getNearbyClaims(location)).thenReturn(nearby);

        try (MockedStatic<BoundaryVisualization> visualization = mockStatic(BoundaryVisualization.class))
        {
            click(store, player, data, nested, 2, 2);
            assertSame(first, data.claimMerging);
            verify(first).checkPermission(player, ClaimPermission.Edit, null);
            visualization.verify(() -> BoundaryVisualization.visualizeClaim(player, first, VisualizationType.ADMIN_CLAIM));
            visualization.verify(() -> BoundaryVisualization.mergeNearbyClaims(player, nearby));
            click(store, player, data, second, 14, 14);
            verify(store).mergeClaims(player, data, first, second, null);
            assertNull(data.mergeFirstDepthPoint);
            assertNull(data.mergeSecondEdgeIndex);
            assertNull(data.mergeSecondDepthPoint);
        }
    }

    @Test
    void toolRequiresAnInteriorNibAtBothEndsAndUsesDepthOnlyInsideTheClaim()
    {
        Player player = mock(Player.class);
        when(player.getLocation()).thenReturn(new Location(null, 1, 64, 5));
        DataStore store = mock(DataStore.class);
        PlayerData data = new PlayerData();
        Claim first = mock(Claim.class);
        when(first.getID()).thenReturn(1L);
        when(first.getBoundaryPolygon()).thenReturn(claimWithNarrowNib(0, 0));
        Claim second = mock(Claim.class);
        when(second.getID()).thenReturn(2L);
        when(second.getBoundaryPolygon()).thenReturn(claimWithNarrowNib(12, 12));

        try (MockedStatic<BoundaryVisualization> visualization = mockStatic(BoundaryVisualization.class))
        {
            click(store, player, data, first, 0, 0);
            assertNull(data.claimMerging);
            click(store, player, data, first, 1, 0);
            assertSame(first, data.claimMerging);
            assertEquals(0, data.mergeEdgeIndex);
            assertEquals(new OrthogonalPoint2i(1, 5), data.mergeFirstDepthPoint);
            visualization.verify(() -> BoundaryVisualization.visualizeClaim(player, first, VisualizationType.CLAIM));
            click(store, player, data, second, 12, 12);
            verify(store, never()).mergeClaims(player, data, first, second, 0);
            click(store, player, data, second, 13, 12);
            verify(store).mergeClaims(player, data, first, second, 0);
            assertEquals(0, data.mergeSecondEdgeIndex);
            assertEquals(new OrthogonalPoint2i(13, 12), data.mergeSecondDepthPoint);
        }
    }

    @Test
    void toolRejectsAnUneditableClaimOnEitherClickAndKeepsTheFirstSelectionForRetry()
    {
        Player player = mock(Player.class);
        DataStore store = mock(DataStore.class);
        PlayerData data = new PlayerData();
        Claim denied = mock(Claim.class);
        when(denied.getID()).thenReturn(2L);
        when(denied.checkPermission(player, ClaimPermission.Edit, null)).thenReturn(() -> "Denied");
        click(store, player, data, denied, 2, 2);
        assertNull(data.claimMerging);

        Claim first = mock(Claim.class);
        when(first.getID()).thenReturn(1L);
        data.claimMerging = first;
        data.mergeEdgeIndex = 3;
        click(store, player, data, first, 1, 1);
        click(store, player, data, denied, 2, 2);
        verify(store, never()).mergeClaims(player, data, first, denied, 3);
        verify(first, never()).checkPermission(player, ClaimPermission.Edit, null);
        assertSame(first, data.claimMerging);
        assertEquals(3, data.mergeEdgeIndex);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void mergeClearsBothNibsAndOnlyStaysInMergeModeOnSuccess(boolean sameWorld)
    {
        DataStore store = mock(DataStore.class, withSettings().useConstructor());
        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        Claim first = claim(1L, null, 0, 0, 4, 4);
        Claim second = claim(2L, null, 8, 8, 12, 12);
        putInWorld(first, world);
        putInWorld(second, sameWorld ? world : mock(World.class));
        Player player = mock(Player.class);
        PlayerData data = new PlayerData();
        data.shovelMode = ShovelMode.Merge;
        selectMergeEdges(data, first);
        doCallRealMethod().when(store).mergeClaims(player, data, first, second, 1, null, null);

        try (MockedStatic<BoundaryVisualization> visualization = mockStatic(BoundaryVisualization.class))
        {
            store.mergeClaims(player, data, first, second, 1, null, null);
            if (sameWorld)
            {
                verify(store).saveClaim(first);
                verify(store).deleteClaim(second);
                visualization.verify(() -> BoundaryVisualization.mergeNearbyClaims(player, Collections.singleton(first)));
            }
            else
            {
                verify(store, never()).saveClaim(first);
                verify(store, never()).deleteClaim(second);
            }
        }
        assertEquals(sameWorld ? ShovelMode.Merge : ShovelMode.Basic, data.shovelMode);
        assertMergeSelectionCleared(data);
    }

    @Test
    void equippingTheShovelClearsMergeSelectionButRetainsShapedSubdivisionMode()
    {
        Player player = mock(Player.class);
        PlayerInventory inventory = mock(PlayerInventory.class);
        ItemStack shovel = mock(ItemStack.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItemInMainHand()).thenReturn(shovel);
        when(shovel.getType()).thenReturn(Material.GOLDEN_SHOVEL);
        when(player.getUniqueId()).thenReturn(OWNER);
        PlayerData data = mock(PlayerData.class);
        data.shovelMode = ShovelMode.ShapedSubdivide3D;
        Claim parent = mock(Claim.class);
        data.claimSubdividing = parent;
        selectMergeEdges(data, parent);

        GriefPrevention plugin = mock(GriefPrevention.class);
        plugin.config_claims_modificationTool = Material.GOLDEN_SHOVEL;
        plugin.dataStore = mock(DataStore.class);
        when(plugin.dataStore.getPlayerData(OWNER)).thenReturn(data);
        GriefPrevention previous = GriefPrevention.instance;
        try
        {
            GriefPrevention.instance = plugin;
            EquipShovelProcessingTask feedback = new EquipShovelProcessingTask(player);
            assertMergeSelectionCleared(data);
            Location first = new Location(null, 3, 64, 7);
            data.lastShovelLocation = first;
            data.claimResizing = parent;
            feedback.run();
            assertSame(first, data.lastShovelLocation);
            assertSame(parent, data.claimResizing);
        }
        finally
        {
            GriefPrevention.instance = previous;
        }
        assertMergeSelectionCleared(data);
        assertEquals(ShovelMode.ShapedSubdivide3D, data.shovelMode);
        assertSame(parent, data.claimSubdividing);
    }

    private static void selectMergeEdges(PlayerData data, Claim first)
    {
        data.claimMerging = first;
        data.mergeEdgeIndex = 1;
        data.mergeSecondEdgeIndex = 3;
        data.mergeFirstDepthPoint = new OrthogonalPoint2i(2, 2);
        data.mergeSecondDepthPoint = new OrthogonalPoint2i(10, 10);
    }

    private static void assertMergeSelectionCleared(PlayerData data)
    {
        assertNull(data.claimMerging);
        assertNull(data.mergeEdgeIndex);
        assertNull(data.mergeSecondEdgeIndex);
        assertNull(data.mergeFirstDepthPoint);
        assertNull(data.mergeSecondDepthPoint);
    }

    private static void click(DataStore store, Player player, PlayerData data, Claim claim, int x, int z)
    {
        Block block = mock(Block.class);
        Location location = new Location(null, x, 64, z);
        when(block.getLocation()).thenReturn(location);
        when(block.getX()).thenReturn(x);
        when(block.getZ()).thenReturn(z);
        when(store.getClaimAt(location, true, data.lastClaim)).thenReturn(claim);
        ClaimMergeInteraction.handle(store, player, data, block);
    }

    private static OrthogonalPolygon claimWithNarrowNib(int offsetX, int offsetZ)
    {
        return OrthogonalPolygon.fromClosedPath(Arrays.asList(
                point(offsetX, offsetZ, 0, 0),
                point(offsetX, offsetZ, 2, 0),
                point(offsetX, offsetZ, 2, 4),
                point(offsetX, offsetZ, 6, 4),
                point(offsetX, offsetZ, 6, 8),
                point(offsetX, offsetZ, 0, 8),
                point(offsetX, offsetZ, 0, 0)));
    }

    private static OrthogonalPoint2i point(int offsetX, int offsetZ, int x, int z)
    {
        return new OrthogonalPoint2i(offsetX + x, offsetZ + z);
    }

    private static Claim claim(long id, UUID owner, int minX, int minZ, int maxX, int maxZ)
    {
        return new Claim(
                new Location(null, minX, 0, minZ),
                new Location(null, maxX, 0, maxZ),
                owner,
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyList(),
                id);
    }

    private static void putInWorld(Claim claim, World world)
    {
        claim.lesserBoundaryCorner.setWorld(world);
        claim.greaterBoundaryCorner.setWorld(world);
        claim.inDataStore = true;
    }
}

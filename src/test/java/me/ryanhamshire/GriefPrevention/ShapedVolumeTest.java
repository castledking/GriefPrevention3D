package me.ryanhamshire.GriefPrevention;

import com.griefprevention.geometry.OrthogonalPoint2i;
import com.griefprevention.geometry.OrthogonalPolygon;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Hopper;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.entity.Player;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("null")
class ShapedVolumeTest {
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final PlayerData data = new PlayerData();
    private final GriefPrevention previous = GriefPrevention.instance;
    private final DataStore store = mock(DataStore.class, withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
    private final OrthogonalPolygon polygon = outline();
    private MockedStatic<Bukkit> bukkit;
    private Claim root;

    static OrthogonalPolygon outline() {
        List<OrthogonalPoint2i> points = new ArrayList<>(ShapedSubdivisionTest.lShape());
        points.add(points.get(0));
        return OrthogonalPolygon.fromClosedPath(points);
    }

    @BeforeEach
    void setUp() {
        GriefPrevention.instance = mock(GriefPrevention.class);
        GriefPrevention.instance.config_claims_allowNestedSubClaims = true;
        bukkit = mockStatic(Bukkit.class);
        PluginManager plugins = mock(PluginManager.class);
        bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
        when(world.getName()).thenReturn("world");
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getBlockAt(any(Location.class))).thenReturn(mock(Block.class));
        WorldBorder border = mock(WorldBorder.class);
        when(world.getWorldBorder()).thenReturn(border);
        when(border.isInside(any(Location.class))).thenReturn(true);
        store.nextClaimID = 2L;
        doAnswer(invocation -> store.nextClaimID++).when(store).incrementNextClaimID();
        root = new Claim(new Location(world, 0, -64, 0), new Location(world, 20, 320, 20), UUID.randomUUID(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), 1L);
        when(player.getUniqueId()).thenReturn(root.getOwnerID());
        store.addClaim(root, false);
    }

    @AfterEach
    void tearDown() {
        GriefPrevention.instance = previous;
        bukkit.close();
    }

    private Claim create(Claim parent, OrthogonalPolygon footprint, int firstY, int secondY) {
        CreateClaimResult result = store.createShapedSubdivision(world, footprint, parent, player, firstY, secondY);
        assertTrue(result.succeeded);
        assertNotNull(result.claim);
        return result.claim;
    }

    @Test
    void stackedVolumesChooseTheirOwnLayerWithAndWithoutACachedClaim() {
        Claim low = create(root, polygon, 0, -3);
        Claim high = create(root, polygon, 1, 1);
        assertTrue(low.isShapedSubdivision());
        assertTrue(low.is3D());
        assertEquals(-3, low.getMinY());
        assertEquals(0, low.getMaxY());
        assertEquals(1, high.getClaimBounds().yHeight());
        assertSame(high, store.getClaim(high.getID()));
        assertSame(low, store.getClaimAt(new Location(world, 1, 0.75, 1), false, high));
        assertSame(high, store.getClaimAt(new Location(world, 1, 1, 1), false, null));
        assertSame(root, store.getClaimAt(new Location(world, 1, 2, 1), true, high));
        assertSame(root, store.getClaimAt(new Location(world, 8, 0, 1), false, low));

        OrthogonalPolygon notch = OrthogonalPolygon.fromRectangle(6, 0, 9, 2);
        Claim other = create(root, notch, -2, 1);
        assertSame(other, store.getClaimAt(new Location(world, 8, 0, 1), false, root));
        assertSame(low, store.createShapedSubdivision(world, polygon, root, player, -5, -3).claim);
        assertFalse(store.createShapedSubdivision(world, polygon, root, player).succeeded);
        assertFalse(store.updateShapedClaim(player, data, high, polygon, 0, 1).succeeded);
        assertEquals(1, high.getMinY());
        assertFalse(store.updateShapedClaim(player, data, low, OrthogonalPolygon.fromRectangle(0, 0, 10, 10)).succeeded);
        assertTrue(store.updateShapedClaim(player, data, low, polygon, 0, -4).succeeded);
        assertTrue(store.updateShapedClaim(player, data, low, polygon).succeeded);
        assertEquals(-4, low.getMinY());
        assertEquals(0, low.getMaxY());
    }

    @Test
    void identicalNestedVolumesResolveToTheChildAndDoNotLoseTheirFootprintOnResize() {
        Claim outer = create(root, polygon, 42, 51);
        Claim inner = create(outer, polygon, 51, 42);
        Location at = new Location(world, 2, 46, 8);
        assertSame(inner, store.getClaimAt(at, false, null));
        assertSame(inner, store.getClaimAt(at, false, outer));
        assertFalse(store.resizeClaim(outer, 0, 10, 43, 51, 0, 10, player).succeeded);
        assertFalse(store.resizeClaim(inner, 0, 9, 42, 51, 0, 10, player).succeeded);
        assertTrue(store.resizeClaim(inner, 0, 10, 50, 45, 0, 10, player).succeeded);
        assertEquals(45, inner.getMinY());
        assertEquals(50, inner.getMaxY());
        assertEquals(polygon.corners(), inner.getBoundaryPolygon().corners());
        assertSame(outer, store.getClaimAt(new Location(world, 2, 44, 8), false, inner));
    }

    @Test
    void parentAndNestedChildAreCheckedInAllThreeDimensions() {
        Claim outer = create(root, polygon, 30, 40);
        OrthogonalPolygon leg = OrthogonalPolygon.fromRectangle(1, 1, 3, 8);
        assertFalse(store.createShapedSubdivision(world, leg, outer, player, 29, 40).succeeded);
        assertFalse(store.createShapedSubdivision(world, leg, outer, player, 30, 41).succeeded);
        assertFalse(store.createShapedSubdivision(world, leg, outer, player).succeeded);
        assertFalse(store.createShapedSubdivision(world, OrthogonalPolygon.fromRectangle(1, 1, 8, 8),
                outer, player, 30, 40).succeeded);
        Claim inner = create(outer, leg, 40, 30);
        assertSame(inner, store.getClaimAt(new Location(world, 1, 35, 1), false, root));
        assertFalse(store.updateShapedClaim(player, data, inner, leg, 29, 38).succeeded);
        assertFalse(store.updateShapedClaim(player, data, outer, polygon, 31, 40).succeeded);
        assertFalse(store.updateShapedClaim(player, data, outer, OrthogonalPolygon.fromRectangle(0, 0, 2, 10)).succeeded);
        assertEquals(30, outer.getMinY());
        assertEquals(40, outer.getMaxY());
        assertEquals(polygon.corners(), outer.getBoundaryPolygon().corners());
        GriefPrevention.instance.config_claims_allowNestedSubClaims = false;
        assertFalse(store.createShapedSubdivision(world, OrthogonalPolygon.fromRectangle(5, 5, 9, 9),
                outer, player, 31, 39).succeeded);
    }

    @Test
    void staleShapedPreviewsCannotOverwriteAnotherWallOrChangedOwnership() {
        Claim child = create(root, polygon, 20, 25);
        DataStore.ResizeState pending = store.beginResize(child);
        OrthogonalPolygon box = OrthogonalPolygon.fromRectangle(0, 0, 10, 10);
        assertTrue(store.commitShapedResize(player, data, pending, box, 20, 25).succeeded);
        // Same bounding box, different footprint. A coordinate-only check would lose the edit.
        assertFalse(store.commitShapedResize(player, data, pending, polygon, 20, 26).succeeded);
        assertEquals(box, child.getBoundaryPolygon());
        assertEquals(25, child.getMaxY());
        DataStore.ResizeState beforeTransfer = store.beginResize(child);
        root.ownerID = UUID.randomUUID();
        assertFalse(store.commitShapedResize(player, data, beforeTransfer, box, 20, 27).succeeded);
        assertEquals(25, child.getMaxY());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void doubleChestTransfersCheckBothSidesOfANewSubdivision(boolean push) {
        GriefPrevention.instance.config_claims_hoppersRequireBuildTrust = true;
        BlockEventHandler handler = new BlockEventHandler(store);
        Inventory left = mock(Inventory.class);
        Inventory right = mock(Inventory.class);
        DoubleChestInventory chest = mock(DoubleChestInventory.class);
        when(chest.getLeftSide()).thenReturn(left);
        when(chest.getRightSide()).thenReturn(right);
        when(chest.getLocation()).thenReturn(new Location(world, 4.5, 45, 2));
        when(left.getLocation()).thenReturn(new Location(world, 4, 45, 2));
        when(right.getLocation()).thenReturn(new Location(world, 5, 45, 2));
        Inventory hopper = mock(Inventory.class);
        Hopper holder = mock(Hopper.class);
        when(hopper.getHolder()).thenReturn(holder);
        when(hopper.getLocation()).thenReturn(new Location(world, 4, push ? 46 : 44, 2));
        InventoryMoveItemEvent event = mock(InventoryMoveItemEvent.class);
        when(event.getInitiator()).thenReturn(hopper);
        when(event.getSource()).thenReturn(push ? hopper : chest);
        when(event.getDestination()).thenReturn(push ? chest : hopper);

        handler.onInventoryMoveItem(event);
        verify(event, never()).setCancelled(true);
        Claim room = create(root, polygon, 44, 46);
        // The hopper and the chest midpoint are in the room. The right half is in the notch.
        handler.onInventoryMoveItem(event);
        verify(event).setCancelled(true);
        clearInvocations(event);
        GriefPrevention.instance.config_claims_hoppersRequireBuildTrust = false;
        handler.onInventoryMoveItem(event);
        verify(event, never()).setCancelled(true);
        GriefPrevention.instance.config_claims_hoppersRequireBuildTrust = true;
        assertTrue(store.updateShapedClaim(player, data, room, OrthogonalPolygon.fromRectangle(0, 0, 10, 10)).succeeded);
        handler.onInventoryMoveItem(event);
        verify(event, never()).setCancelled(true);
    }

    @Test
    void aNestedRoomWinsFromEveryCachedLevelAndRootLookupsAlwaysFindTheOwner() {
        Claim outer = store.createShapedSubdivision(world, polygon, root, player).claim;
        Claim inner = store.createShapedSubdivision(world,
                OrthogonalPolygon.fromRectangle(1, 1, 3, 7), outer, player).claim;
        assertNotNull(inner);
        Location point = new Location(world, 2, 24, 5);
        for (Claim cache : Arrays.asList(null, root, outer, inner)) {
            assertSame(inner, store.getClaimAt(point, false, cache));
            assertSame(root, store.getClaimAt(point, false, true, cache));
        }
        assertFalse(store.resizeClaim(root, 0, 2, -64, 320, 0, 20, player).succeeded);
    }

    @Test
    void rectangularFloorsRespectFractionsAndHeightAgnosticSurfaceInspections() {
        Claim room = new Claim(new Location(world, 1, -5, 1), new Location(world, 4, -2, 4),
                null, Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                true, 2L, true);
        room.parent = root;
        store.addClaim(room, false);
        for (Claim cache : Arrays.asList(null, room, root)) {
            assertSame(room, store.getClaimAt(new Location(world, 2, -1.1, 2), false, cache));
            assertSame(root, store.getClaimAt(new Location(world, 2, -5.1, 2), false, cache));
            assertSame(root, store.getClaimAt(new Location(world, 2, -1, 2), true, cache));
            assertSame(root, store.getClaimAt(new Location(world, 2, -4, 2), false, true, cache));
        }
    }

    @Test
    void fireCannotEnterAFlatSubdivisionThroughItsParentsOuterWall() {
        Claim room = store.createShapedSubdivision(world, polygon, root, player).claim;
        assertNotNull(room);
        when(GriefPrevention.instance.claimsEnabledForWorld(world)).thenReturn(true);
        GriefPrevention.instance.config_fireSpreads = true;
        GriefPrevention.instance.config_claims_firespreads = true;
        Block source = mock(Block.class);
        Block target = mock(Block.class);
        BlockState fire = mock(BlockState.class);
        when(target.getWorld()).thenReturn(world);
        when(target.getLocation()).thenReturn(new Location(world, 0, 70, 1));
        when(fire.getType()).thenReturn(Material.FIRE);
        BlockEventHandler handler = new BlockEventHandler(store);
        when(source.getLocation()).thenReturn(new Location(world, -1, 70, 1));
        BlockSpreadEvent crossing = new BlockSpreadEvent(target, source, fire);
        handler.onBlockSpread(crossing);
        assertTrue(crossing.isCancelled());
        when(source.getLocation()).thenReturn(new Location(world, 1, 70, 1));
        BlockSpreadEvent allowed = new BlockSpreadEvent(target, source, fire);
        handler.onBlockSpread(allowed);
        assertFalse(allowed.isCancelled());
        GriefPrevention.instance.config_claims_firespreads = false;
        BlockSpreadEvent disabled = new BlockSpreadEvent(target, source, fire);
        handler.onBlockSpread(disabled);
        assertTrue(disabled.isCancelled());
    }

    @Test
    void worldLimitsAndTwoDimensionalCreationAreIndependent() {
        assertFalse(store.createShapedSubdivision(mock(World.class), polygon, root, player, 0, 1).succeeded);
        assertFalse(store.createShapedSubdivision(world, polygon, root, player, -65, 20).succeeded);
        assertFalse(store.createShapedSubdivision(world, polygon, root, player, 20, 320).succeeded);
        Claim full = create(root, polygon, -64, 319);
        assertFalse(store.updateShapedClaim(player, data, full, polygon, 320, 0).succeeded);
        assertTrue(full.is3D());
        CreateClaimResult normal = store.createShapedSubdivision(world,
                OrthogonalPolygon.fromRectangle(11, 11, 15, 15), root, player);
        assertTrue(normal.succeeded);
        assertTrue(normal.claim.isShaped());
        assertFalse(normal.claim.is3D());
    }

    @Test
    void yamlRestoresNestedVolumeIdsAndSpatialIndex() throws Exception {
        root.setInheritNothingForNewSubdivisions(true);
        Claim outer = create(root, polygon, 30, 40);
        Claim inner = create(outer, OrthogonalPolygon.fromRectangle(1, 1, 3, 8), 39, 34);
        FlatFileDataStore files = new FlatFileDataStore(false);
        try {
            String yaml = files.getYamlForClaim(root);
            Claim loaded = files.loadClaim(yaml, new ArrayList<>(), 5L, 1L, Collections.singletonList(world));
            files.addClaim(loaded, false);
            Claim restored = files.getClaim(inner.getID());
            assertNotNull(restored);
            assertEquals(inner.getClaimBounds(), restored.getClaimBounds());
            assertEquals(outer.getClaimBounds(), restored.parent.getClaimBounds());
            assertSame(restored, files.getClaimAt(new Location(world, 1, 36, 1), false, loaded));
            assertSame(loaded, files.getClaimAt(new Location(world, 8, 36, 1), false, restored));
            assertEquals(3, files.getClaimSnapshots().size());
        } finally {
            files.close();
        }
    }

    @Test
    void staleInvalidShapeDataOnA3DRootCannotPreventLoading() throws Exception {
        FlatFileDataStore files = new FlatFileDataStore(false);
        try {
            String yaml = "Lesser Boundary Corner: world;0;10;0\nGreater Boundary Corner: world;20;20;20\n"
                    + "Owner: ''\nIs3D: true\nShape Corners: ['not,geometry']\n";
            Claim loaded = files.loadClaim(yaml, new ArrayList<>(), 5L, 1L, Collections.singletonList(world));
            assertTrue(loaded.is3D());
            assertFalse(loaded.isShaped());
            assertTrue(loaded.contains(new Location(world, 10, 15, 10), false, false));
        } finally {
            files.close();
        }
    }

    @Test
    void sqlRestoresNestedVolumesAfterAllParentsAreLinked() throws Exception {
        Claim outer = create(root, polygon, 30, 40);
        Claim inner = create(outer, OrthogonalPolygon.fromRectangle(1, 1, 3, 8), 39, 34);
        Server server = mock(Server.class);
        bukkit.when(Bukkit::getServer).thenReturn(server);
        when(server.getWorlds()).thenReturn(Collections.singletonList(world));
        String url = "jdbc:h2:mem:volume_" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE";
        DatabaseDataStore database = new DatabaseDataStore(DatabaseConfig.of(url, "sa", ""), false);
        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            database.saveClaims(Arrays.asList(inner, outer, root));
            database.flushPendingWrites();
            Method load = DatabaseDataStore.class.getDeclaredMethod("loadClaimsFromDatabase", Connection.class);
            load.setAccessible(true);
            load.invoke(database, connection);
            Claim restored = database.getClaim(inner.getID());
            assertNotNull(restored);
            assertEquals(inner.getClaimBounds(), restored.getClaimBounds());
            assertEquals(outer.getClaimBounds(), restored.parent.getClaimBounds());
            assertSame(restored, database.getClaimAt(new Location(world, 1, 36, 1), false, database.getClaim(1L)));
            assertSame(restored.parent, database.getClaimAt(new Location(world, 1, 31, 1), false, restored));
            assertEquals(3, database.getClaimSnapshots().size());
        } finally {
            database.close();
        }
    }
}

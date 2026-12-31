package me.ryanhamshire.GriefPrevention;

import com.griefprevention.test.ServerMocks;
import com.griefprevention.visualization.BoundaryVisualization;
import com.griefprevention.visualization.VisualizationType;
import me.ryanhamshire.GriefPrevention.events.StartClaimCreationEvent;
import me.ryanhamshire.GriefPrevention.events.StartClaimResizeEvent;
import me.ryanhamshire.GriefPrevention.events.StartSubdivideClaimCreationEvent;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClaimToolStartEventTest {
    private static final PluginManager events = mock(PluginManager.class);
    private final Player player = mock(Player.class);
    private final Block block = mock(Block.class);
    private final World world = mock(World.class);
    private final Location location = new Location(world, 4, 64, 7);
    private final PlayerData data = new PlayerData();
    private final DataStore store = mock(DataStore.class);
    private PlayerEventHandler handler;

    @BeforeAll
    static void setupServer() {
        Server server = ServerMocks.newServer();
        when(server.getPluginManager()).thenReturn(events);
        Bukkit.setServer(server);
    }

    @AfterAll
    static void stopServer() {
        GriefPrevention.instance = null;
        ServerMocks.unsetBukkitServer();
    }

    @BeforeEach
    void setupClick() {
        reset(events);
        GriefPrevention plugin = mock(GriefPrevention.class);
        GriefPrevention.instance = plugin;
        when(plugin.getLogger()).thenReturn(mock(java.util.logging.Logger.class));
        plugin.dataStore = store;
        plugin.config_pvp_blockedCommands = new ArrayList<>();
        plugin.config_claims_commandsRequiringAccessTrust = new ArrayList<>();
        plugin.config_spam_monitorSlashCommands = new ArrayList<>();
        plugin.config_eavesdrop_whisperCommands = new ArrayList<>();
        plugin.config_claims_modificationTool = Material.GOLDEN_SHOVEL;
        plugin.config_claims_useClaimSelectSessions = true;
        plugin.config_claims_allowNestedSubClaims = true;
        when(plugin.claimsEnabledForWorld(world)).thenReturn(true);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getWorld()).thenReturn(world);
        when(player.getEyeLocation()).thenReturn(new Location(world, 3, 65, 6));
        when(player.hasPermission("griefprevention.createclaims")).thenReturn(true);
        when(block.getLocation()).thenReturn(location);
        when(block.getWorld()).thenReturn(world);
        when(block.getType()).thenReturn(Material.STONE);
        when(block.getX()).thenReturn(4);
        when(block.getZ()).thenReturn(7);
        when(block.getY()).thenReturn(64);
        when(store.getPlayerData(player.getUniqueId())).thenReturn(data);
        handler = new PlayerEventHandler(store, plugin);
    }

    private void click(EquipmentSlot hand) {
        ItemStack shovel = mock(ItemStack.class);
        when(shovel.getType()).thenReturn(Material.GOLDEN_SHOVEL);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItemInMainHand()).thenReturn(hand == EquipmentSlot.OFF_HAND ? new ItemStack(Material.AIR) : shovel);
        when(GriefPrevention.instance.getItemInHand(player, hand)).thenReturn(shovel);
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(hand);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(event.getMaterial()).thenReturn(Material.GOLDEN_SHOVEL);
        when(event.getClickedBlock()).thenReturn(block);
        handler.onPlayerInteract(event);
    }

    private Claim claimAtClick(boolean corner) {
        Claim claim = mock(Claim.class);
        claim.children = new ArrayList<>();
        claim.parent = mock(Claim.class);
        claim.inDataStore = true;
        when(claim.getLesserBoundaryCorner()).thenReturn(location);
        when(claim.getGreaterBoundaryCorner()).thenReturn(new Location(world, 17, 70, 19));
        when(claim.is3D()).thenReturn(true);
        when(claim.contains(location, true, false)).thenReturn(true);
        when(claim.getCornerIndexAt(4, 7)).thenReturn(corner ? 0 : -1);
        when(claim.parent.getCornerIndexAt(4, 7)).thenReturn(-1);
        when(store.getClaimAt(location, false, null)).thenReturn(claim);
        return claim;
    }

    private void enableBasic3D() {
        GriefPrevention plugin = GriefPrevention.instance;
        plugin.config_claims_allow3DClaims = true;
        plugin.config_claims_use2DClaimBlockCostFor3DClaims = true;
        plugin.config_claims_minimum3DClaimSize = 5;
        plugin.config_claims_minWidth = 10;
        plugin.config_claims_minArea = 100;
        plugin.config_claims_claimsExtendIntoGroundDistance = 5;
        when(player.hasPermission("griefprevention.claims")).thenReturn(true);
        when(player.hasPermission("griefprevention.3dclaims")).thenReturn(true);
        when(world.getMaxHeight()).thenReturn(320);
        data.shovelMode = ShovelMode.Basic3D;
        data.playerID = player.getUniqueId();
        data.setAccruedClaimBlocks(25);
        data.setBonusClaimBlocks(0);
        store.claims = new ArrayList<>();
    }

    private void aimAt(int x, int y, int z) {
        when(block.getLocation()).thenReturn(new Location(world, x, y, z));
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(y);
        when(block.getZ()).thenReturn(z);
    }

    @ParameterizedTest
    @EnumSource(value = EquipmentSlot.class, names = {"HAND", "OFF_HAND"})
    @NullSource
    void playerVolumeUsesExactCornersAndChargesOnlyItsFootprint(EquipmentSlot hand) {
        enableBasic3D();
        new EquipShovelProcessingTask(player);
        assertEquals(ShovelMode.Basic3D, data.shovelMode);
        // A height-blind lookup would select the owner of the floor below.
        when(store.getClaimAt(location, true, null)).thenReturn(mock(Claim.class));
        CreateClaimResult result = new CreateClaimResult();
        result.succeeded = true;
        result.claim = mock(Claim.class);
        when(result.claim.is3D()).thenReturn(true);
        when(store.createClaim(world, 4, 8, 64, 60, 7, 11, data.playerID, null, null, player, true))
                .thenReturn(result);
        try (MockedStatic<BoundaryVisualization> markers = mockStatic(BoundaryVisualization.class)) {
            click(hand);
            verify(events).callEvent(isA(StartClaimCreationEvent.class));
            assertEquals(location, data.lastShovelLocation);
            markers.verify(() -> BoundaryVisualization.visualizeArea(eq(player), any(BoundingBox.class),
                    eq(VisualizationType.INITIALIZE_ZONE_3D), eq(64)));
            aimAt(8, 60, 11);
            click(hand);
            verify(store).createClaim(world, 4, 8, 64, 60, 7, 11, data.playerID, null, null, player, true);
            assertNull(data.lastShovelLocation);
            markers.verify(() -> BoundaryVisualization.visualizeClaim(player, result.claim, VisualizationType.CLAIM_3D, block));
        }
    }

    @ParameterizedTest
    @CsvSource({"7,68,11,25", "8,67,11,25", "8,68,10,25", "8,68,11,24", "65539,68,65542,25"})
    void invalidVolumeOrUnpaidFootprintKeepsFirstCorner(int x, int y, int z, int balance) {
        enableBasic3D();
        data.setAccruedClaimBlocks(balance);
        data.lastShovelLocation = location;
        aimAt(x, y, z);
        click(EquipmentSlot.HAND);
        verify(store, never()).createClaim(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), any(), any(), anyBoolean());
        assertEquals(location, data.lastShovelLocation);
    }

    @Test
    void volumePricingChargesBothVerticalEndpointsForDownwardSelections() {
        enableBasic3D();
        GriefPrevention.instance.config_claims_use2DClaimBlockCostFor3DClaims = false;
        data.setAccruedClaimBlocks(124);
        data.lastShovelLocation = location;
        aimAt(8, 60, 11);
        click(EquipmentSlot.HAND);
        verify(store, never()).createClaim(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), any(), any(), anyBoolean());
        assertEquals(location, data.lastShovelLocation);
        data.setAccruedClaimBlocks(125);
        when(store.createClaim(world, 4, 8, 64, 60, 7, 11, data.playerID, null, null, player, true))
                .thenReturn(new CreateClaimResult());
        click(EquipmentSlot.HAND);
        verify(store).createClaim(world, 4, 8, 64, 60, 7, 11, data.playerID, null, null, player, true);
    }

    @Test
    void revokedPermissionAndConfigChangesCancelPendingVolumes() {
        enableBasic3D();
        data.lastShovelLocation = location;
        aimAt(8, 68, 11);
        when(player.hasPermission("griefprevention.3dclaims")).thenReturn(false);
        click(EquipmentSlot.HAND);
        assertNull(data.lastShovelLocation);
        assertEquals(ShovelMode.Basic, data.shovelMode);
        enableBasic3D();
        data.lastShovelLocation = location;
        GriefPrevention.instance.config_claims_allow3DClaims = false;
        click(EquipmentSlot.HAND);
        assertNull(data.lastShovelLocation);
        assertEquals(ShovelMode.Basic, data.shovelMode);
        verify(store, never()).createClaim(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void playerVolumeResizeSelectsTheActualFloorAndPreservesTheOppositeCorner() {
        enableBasic3D();
        Claim selected = claimAtClick(true);
        selected.parent = null;
        try (MockedStatic<BoundaryVisualization> markers = mockStatic(BoundaryVisualization.class)) {
            click(EquipmentSlot.HAND);
            assertSame(selected, data.claimResizing);
            markers.verify(() -> BoundaryVisualization.visualizeClaim(player, selected, VisualizationType.CLAIM_3D, block));
            aimAt(2, 59, 6);
            click(EquipmentSlot.HAND);
            verify(store).resizeClaimWithChecks(player, data, 2, 17, 59, 70, 6, 19);
        }
    }

    @ParameterizedTest
    @EnumSource(value = EquipmentSlot.class, names = {"HAND", "OFF_HAND"})
    @NullSource
    void cancelledResizeLeavesStateAndMarkersAlone(EquipmentSlot hand) {
        Claim selected = claimAtClick(true);
        doAnswer(inv -> {
            StartClaimResizeEvent event = inv.getArgument(0);
            assertSame(selected, event.getClaim());
            assertSame(player, event.getPlayer());
            assertSame(block, event.getClickedBlock());
            assertNull(data.claimResizing);
            event.setCancelled(true);
            return null;
        }).when(events).callEvent(any(StartClaimResizeEvent.class));
        try (MockedStatic<BoundaryVisualization> markers = mockStatic(BoundaryVisualization.class)) {
            click(hand);
            verify(events).callEvent(any(StartClaimResizeEvent.class));
            assertNull(data.claimResizing);
            assertFalse(data.claimSelectionActive);
            assertNull(data.lastShovelLocation);
            markers.verifyNoInteractions();
        }
    }

    @ParameterizedTest
    @EnumSource(value = EquipmentSlot.class, names = {"HAND", "OFF_HAND"})
    @NullSource
    void resizeSelectsOnlyTheIntendedVolume(EquipmentSlot hand) {
        Claim selected = claimAtClick(true);
        try (MockedStatic<BoundaryVisualization> markers = mockStatic(BoundaryVisualization.class)) {
            click(hand);
            verify(events).callEvent(any(StartClaimResizeEvent.class));
            assertSame(selected, data.claimResizing);
            assertTrue(data.claimSelectionActive);
            assertEquals(location, data.lastShovelLocation);
            markers.verify(() -> BoundaryVisualization.visualizeClaim(
                    player, selected, VisualizationType.SUBDIVISION_3D, block));
        }
    }

    @ParameterizedTest
    @EnumSource(value = EquipmentSlot.class, names = {"HAND", "OFF_HAND"})
    @NullSource
    void cancellationStopsFirstCornerForNewClaimsAndNestedVolumes(EquipmentSlot hand) {
        doAnswer(inv -> {
            ((Cancellable) inv.getArgument(0)).setCancelled(true);
            return null;
        }).when(events).callEvent(any(StartClaimCreationEvent.class));
        try (MockedStatic<BoundaryVisualization> markers = mockStatic(BoundaryVisualization.class)) {
            click(hand);
            verify(events).callEvent(isA(StartClaimCreationEvent.class));
            assertNull(data.lastShovelLocation);
            data.shovelMode = ShovelMode.Subdivide3D;
            Claim parent = claimAtClick(false);
            when(parent.getLesserBoundaryCorner()).thenReturn(new Location(world, 2, 60, 2));
            click(hand);
            verify(events).callEvent(argThat(event -> event instanceof StartSubdivideClaimCreationEvent
                    && ((StartSubdivideClaimCreationEvent) event).getParent() == parent));
            assertNull(data.claimSubdividing);
            assertNull(data.lastShovelLocation);
            markers.verifyNoInteractions();
        }
    }
}

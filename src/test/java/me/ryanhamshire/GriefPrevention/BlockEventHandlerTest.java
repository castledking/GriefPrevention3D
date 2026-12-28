package me.ryanhamshire.GriefPrevention;

import com.griefprevention.test.ServerMocks;
import me.ryanhamshire.GriefPrevention.util.BoundingBox;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.projectiles.BlockProjectileSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.ArgumentMatchers.nullable;
import org.mockito.MockedStatic;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.util.Collections;

@SuppressWarnings("null")
public class BlockEventHandlerTest
{
    private static final UUID PLAYER_UUID = UUID.fromString("fa8d60a7-9645-4a9f-b74d-173966174739");

    @BeforeAll
    static void beforeAll()
    {
        Server server = ServerMocks.newServer();
        doAnswer(invocation ->
        {
            Tag<?> tag = mock();
            doReturn(Collections.emptySet()).when(tag).getValues();
            return tag;
        }).when(server).getTag(notNull(), notNull(), notNull());
        Bukkit.setServer(server);

        // Force initialization of InventoryType before tests run.
        // In 1.21.10+, InventoryType depends on MenuType which requires registry lookups.
        // Initializing here ensures this happens with proper mocks, not mid-stubbing.
        InventoryType.values();

        // Touch class to load material list.
        //noinspection ResultOfMethodCallIgnored
        BlockEventHandler.class.getName();
    }

    @AfterAll
    static void afterAll()
    {
        ServerMocks.unsetBukkitServer();
    }

    @BeforeEach
    void setPlugin()
    {
        GriefPrevention.instance = mock(GriefPrevention.class);
    }

    @Test
    void aDownwardPistonCannotPushThroughOrPullFromAClaimCeiling()
    {
        World world = mock(World.class);
        DataStore store = mock(DataStore.class);
        Claim room = boundedRoom(world);
        when(store.getChunkClaims(eq(world),
                any(BoundingBox.class)))
                .thenReturn(Collections.singleton(room));
        GriefPrevention.instance.config_pistonMovement = PistonMode.EVERYWHERE_SIMPLE;
        BlockEventHandler handler = new BlockEventHandler(store);
        for (int y : new int[]{88, 89})
        {
            Block base = atHeight(world, y);
            Block middle = atHeight(world, y - 1);
            Block bottom = atHeight(world, y - 2);
            when(middle.getRelative(BlockFace.DOWN)).thenReturn(bottom);
            when(bottom.getRelative(BlockFace.UP)).thenReturn(middle);
            BlockPistonExtendEvent push = new BlockPistonExtendEvent(base, Collections.singletonList(middle), BlockFace.DOWN);
            BlockPistonRetractEvent pull = new BlockPistonRetractEvent(base, Collections.singletonList(bottom), BlockFace.UP);
            handler.onBlockPistonExtend(push);
            handler.onBlockPistonRetract(pull);
            assertEquals(y == 88, push.isCancelled(), "push from " + y);
            assertEquals(y == 88, pull.isCancelled(), "pull from " + y);
        }
    }

    @Test
    void fallingLiquidChecksTheCeilingAndStillFlowsWithinTheRoomAndInWilderness()
    {
        World world = mock(World.class);
        Claim room = boundedRoom(world);
        DataStore store = mock(DataStore.class);
        when(store.getClaimAt(any(Location.class), eq(false),
                nullable(Claim.class)))
                .thenAnswer(call -> room.contains(call.getArgument(0, Location.class), false, false) ? room : null);
        BlockEventHandler handler = new BlockEventHandler(store);
        for (int y : new int[]{88, 87, 86})
        {
            Block source = atHeight(world, y);
            Block target = atHeight(world, y - 1);
            when(source.getRelative(BlockFace.DOWN)).thenReturn(target);
            BlockFromToEvent fall = new BlockFromToEvent(source, BlockFace.DOWN);
            handler.onBlockFromTo(fall);
            assertEquals(y == 87, fall.isCancelled(), "fall from " + y);
        }
    }

    private static Claim boundedRoom(World world)
    {
        when(GriefPrevention.instance.claimsEnabledForWorld(world)).thenReturn(true);
        return new Claim(new Location(world, -2, 80, -2), new Location(world, 2, 86, 2), null,
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                false, 11L, true);
    }

    private static Block atHeight(World world, int y)
    {
        Block block = mock(Block.class);
        when(block.getWorld()).thenReturn(world);
        when(block.getY()).thenReturn(y);
        when(block.getLocation()).thenReturn(new Location(world, 0, y, 0));
        return block;
    }

    @Test
    void lavaAndFireCannotSpreadIntoAnotherOwnersClaim()
    {
        checkSpread(true, true, new UUID(0, 1), PLAYER_UUID, false);
        checkSpread(true, true, null, PLAYER_UUID, false);
    }

    @Test
    void lavaAndFireRespectGlobalAndClaimSpreadSettings()
    {
        checkSpread(false, true, null, null, false);
        checkSpread(true, false, null, null, true);
        checkSpread(true, false, PLAYER_UUID, PLAYER_UUID, false);
        checkSpread(true, true, PLAYER_UUID, PLAYER_UUID, true);
    }

    @Test
    void unknownLavaSourceCannotIgniteClaim()
    {
        GriefPrevention.instance.config_fireSpreads = true;
        GriefPrevention.instance.config_claims_firespreads = true;
        SpreadSite site = new SpreadSite(PLAYER_UUID, PLAYER_UUID);
        assertTrue(site.lavaCancelled(null));
    }

    @Test
    void mossRespectsClaimOwnershipIndependentlyOfFireSettings()
    {
        assertTrue(new SpreadSite(null, PLAYER_UUID).spreadCancelled(Material.MOSS_BLOCK));
        assertFalse(new SpreadSite(PLAYER_UUID, PLAYER_UUID).spreadCancelled(Material.MOSS_BLOCK));
    }

    private static void checkSpread(boolean global, boolean inClaims, UUID from, UUID to, boolean allowed)
    {
        GriefPrevention.instance.config_fireSpreads = global;
        GriefPrevention.instance.config_claims_firespreads = inClaims;
        SpreadSite site = new SpreadSite(from, to);
        assertEquals(!allowed, site.spreadCancelled(Material.FIRE), "fire spread");
        assertEquals(!allowed, site.lavaCancelled(site.source), "lava ignition");
    }

    private static final class SpreadSite
    {
        private final DataStore store = mock(DataStore.class);
        private final Block source = mock(Block.class), target = mock(Block.class);

        SpreadSite(UUID from, UUID to)
        {
            World world = mock(World.class);
            when(GriefPrevention.instance.claimsEnabledForWorld(world)).thenReturn(true);
            Location start = new Location(world, 7, 64, 9), end = new Location(world, 8, 65, 9);
            when(target.getWorld()).thenReturn(world);
            when(target.getLocation()).thenReturn(end);
            when(source.getLocation()).thenReturn(start);
            if (to == null) return;
            Claim destination = mock(Claim.class);
            when(destination.getOwnerID()).thenReturn(to);
            when(store.getClaimAt(end, false, true, null)).thenReturn(destination);
            if (from == null) return;
            Claim origin = mock(Claim.class);
            when(origin.getOwnerID()).thenReturn(from);
            when(store.getClaimAt(start, false, true, destination)).thenReturn(origin);
        }

        boolean spreadCancelled(Material material)
        {
            BlockState state = mock(BlockState.class);
            when(state.getType()).thenReturn(material);
            BlockSpreadEvent event = new BlockSpreadEvent(target, source, state);
            new BlockEventHandler(store).onBlockSpread(event);
            return event.isCancelled();
        }

        boolean lavaCancelled(Block lava)
        {
            BlockIgniteEvent event = new BlockIgniteEvent(target, BlockIgniteEvent.IgniteCause.LAVA, lava);
            new BlockEventHandler(store).onBlockIgnite(event);
            return event.isCancelled();
        }
    }

    @Test
    void hopperMinecartCannotPullThroughSubdivisionFloor()
    {
        verify(cartPull(true, true)).setCancelled(true);
    }

    @Test
    void hopperMinecartMayPullWithinSameClaim()
    {
        verify(cartPull(true, false), never()).setCancelled(true);
    }

    @Test
    void hopperMinecartRespectsDisabledTransferChecks()
    {
        verify(cartPull(false, true), never()).setCancelled(true);
    }

    private static InventoryMoveItemEvent cartPull(boolean requireTrust, boolean crossesFloor)
    {
        GriefPrevention.instance.config_claims_hoppersRequireBuildTrust = requireTrust;
        DataStore store = mock(DataStore.class);
        Claim parent = mock(Claim.class);
        Claim child = mock(Claim.class);
        World world = mock(World.class);
        Location below = new Location(world, 21, 5, 7);
        Location above = new Location(world, 21, 6, 7);
        when(store.getClaimAt(below, false, null)).thenReturn(parent);
        when(store.getClaimAt(above, false, parent)).thenReturn(crossesFloor ? child : parent);
        when(store.getClaimAt(below, false, parent)).thenReturn(parent);

        Inventory cart = mock(Inventory.class);
        Inventory chest = mock(Inventory.class);
        HopperMinecart holder = mock(HopperMinecart.class);
        when(cart.getHolder()).thenReturn(holder);
        when(cart.getLocation()).thenReturn(new Location(world, 21.5, 5.1, 7.5));
        when(chest.getLocation()).thenReturn(above);
        InventoryMoveItemEvent event = mock(InventoryMoveItemEvent.class);
        when(event.getInitiator()).thenReturn(cart);
        when(event.getSource()).thenReturn(chest);
        when(event.getDestination()).thenReturn(cart);

        new BlockEventHandler(store).onInventoryMoveItem(event);
        if (requireTrust) verify(store).getClaimAt(below, false, null);
        else verify(store, never()).getClaimAt(below, false, null);
        return event;
    }

    @Test
    void looseDropsRespectTheOccupiedBlockAndHopperSetting()
    {
        DataStore store = mock(DataStore.class);
        World world = mock(World.class);
        Claim parent = mock(Claim.class);
        Claim child = mock(Claim.class);
        Location below = new Location(world, 21, 5, 7);
        Location above = new Location(world, 21, 6, 7);
        when(store.getClaimAt(below, false, null)).thenReturn(parent);
        when(store.getClaimAt(below, false, parent)).thenReturn(parent);
        when(store.getClaimAt(above, false, parent)).thenReturn(child);
        Inventory cart = mock(Inventory.class);
        HopperMinecart holder = mock(HopperMinecart.class);
        when(cart.getHolder()).thenReturn(holder);
        when(cart.getLocation()).thenReturn(new Location(world, 21.5, 5.1, 7.5));
        InventoryPickupItemEvent event = mock(InventoryPickupItemEvent.class);
        Item item = mock(Item.class);
        when(event.getInventory()).thenReturn(cart);
        when(event.getItem()).thenReturn(item);
        when(item.getLocation()).thenReturn(new Location(world, 21.5, 6.1, 7.5));
        BlockEventHandler handler = new BlockEventHandler(store);
        handler.onInventoryPickupItem(event);
        verify(event, never()).setCancelled(true);

        GriefPrevention.instance.config_claims_hoppersRequireBuildTrust = true;
        when(item.getLocation()).thenReturn(new Location(world, 21.5, 5.95, 7.5));
        handler.onInventoryPickupItem(event);
        verify(event, never()).setCancelled(true);
        when(item.getLocation()).thenReturn(new Location(world, 21.5, 6.1, 7.5));
        handler.onInventoryPickupItem(event);
        verify(event).setCancelled(true);
    }

    @Test
    void verifyNormalHopperPassthrough()
    {
        // Verify that we don't cancel events for unprotected items.

        Item item = mock(Item.class);
        Inventory inventory = mock(Inventory.class);
        org.bukkit.block.Hopper hopper = mock(org.bukkit.block.Hopper.class);
        InventoryPickupItemEvent event = mock(InventoryPickupItemEvent.class);
        when(item.getMetadata("GP_ITEMOWNER")).thenReturn(Collections.emptyList());
        when(inventory.getHolder()).thenReturn(hopper);
        when(event.getItem()).thenReturn(item);
        when(event.getInventory()).thenReturn(inventory);
        BlockEventHandler handler = new BlockEventHandler(null);

        handler.onInventoryPickupItem(event);

        verify(event, never()).setCancelled(true);
    }

    @Test
    void verifyNoHopperPassthroughWhenItemIsProtected()
    {
        // Verify that we DO cancel events for items that are protected.

        Item item = mock(Item.class);
        when(item.getMetadata("GP_ITEMOWNER"))
                .thenReturn(Collections.singletonList(new FixedMetadataValue(mock(Plugin.class), PLAYER_UUID)));
        Inventory inventory = mock(Inventory.class);
        org.bukkit.block.Hopper hopper = mock(org.bukkit.block.Hopper.class);
        when(inventory.getHolder()).thenReturn(hopper);
        DataStore dataStore = mock(DataStore.class);
        when(dataStore.getPlayerData(PLAYER_UUID)).thenReturn(new PlayerData());
        BlockEventHandler handler = new BlockEventHandler(dataStore);
        InventoryPickupItemEvent event = mock(InventoryPickupItemEvent.class);
        when(event.getInventory()).thenReturn(inventory);
        when(event.getItem()).thenReturn(item);
        Server server = mock(Server.class);
        when(server.getPlayer(PLAYER_UUID)).thenReturn(mock(Player.class));

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class))
        {
            bukkit.when(Bukkit::getServer).thenReturn(server);

            handler.onInventoryPickupItem(event);
        }

        verify(event).setCancelled(true);
    }

    @Test
    void verifyHopperPassthroughWhenItemIsProtectedButOwnerIsOffline()
    {
        // Verify that we don't cancel events for items that are protected, but where
        // the owner of those items is not logged in.
        // This behaviour matches older versions of GriefPrevention.

        Item item = mock(Item.class);
        when(item.getMetadata("GP_ITEMOWNER"))
                .thenReturn(Collections.singletonList(new FixedMetadataValue(mock(Plugin.class), PLAYER_UUID)));
        Inventory inventory = mock(Inventory.class);
        org.bukkit.block.Hopper hopper = mock(org.bukkit.block.Hopper.class);
        when(inventory.getHolder()).thenReturn(hopper);
        BlockEventHandler handler = new BlockEventHandler(null);
        InventoryPickupItemEvent event = mock(InventoryPickupItemEvent.class);
        when(event.getInventory()).thenReturn(inventory);
        when(event.getItem()).thenReturn(item);
        Server server = mock(Server.class);
        when(server.getPlayer(PLAYER_UUID)).thenReturn(null);

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class))
        {
            bukkit.when(Bukkit::getServer).thenReturn(server);

            handler.onInventoryPickupItem(event);
        }

        verify(event, never()).setCancelled(true);
    }

    @AfterEach
    void clearPlugin()
    {
        GriefPrevention.instance = null;
    }

    @Test
    void dispenserInSameClaimMayBreakChorusFlower()
    {
        // Chorus flower farms: a dispenser inside the claim shooting the claim's own flowers.
        ProjectileHitEvent event = projectileHitFromDispenser(Material.CHORUS_FLOWER, true);

        new BlockEventHandler(GriefPrevention.instance.dataStore).chorusFlower(event);

        verify(event, never()).setCancelled(true);
    }

    @Test
    void dispenserInSameClaimMayBreakDecoratedPot()
    {
        ProjectileHitEvent event = projectileHitFromDispenser(Material.DECORATED_POT, true);

        new BlockEventHandler(GriefPrevention.instance.dataStore).chorusFlower(event);

        verify(event, never()).setCancelled(true);
    }

    @Test
    void dispenserOutsideClaimMayNotBreakChorusFlower()
    {
        ProjectileHitEvent event = projectileHitFromDispenser(Material.CHORUS_FLOWER, false);

        new BlockEventHandler(GriefPrevention.instance.dataStore).chorusFlower(event);

        verify(event).setCancelled(true);
    }

    private static ProjectileHitEvent projectileHitFromDispenser(Material hitType, boolean dispenserInClaim)
    {
        GriefPrevention plugin = mock(GriefPrevention.class);
        DataStore dataStore = mock(DataStore.class);
        plugin.dataStore = dataStore;
        GriefPrevention.instance = plugin;

        World world = mock(World.class);
        when(plugin.claimsEnabledForWorld(world)).thenReturn(true);

        Claim claim = mock(Claim.class);
        Location hitLocation = mock(Location.class);
        Block hitBlock = mock(Block.class);
        when(hitBlock.getType()).thenReturn(hitType);
        when(hitBlock.getLocation()).thenReturn(hitLocation);
        when(dataStore.getClaimAt(hitLocation, false, null)).thenReturn(claim);

        Location dispenserLocation = mock(Location.class);
        Block dispenserBlock = mock(Block.class);
        when(dispenserBlock.getLocation()).thenReturn(dispenserLocation);
        BlockProjectileSource dispenser = mock(BlockProjectileSource.class);
        when(dispenser.getBlock()).thenReturn(dispenserBlock);
        when(dataStore.getClaimAt(dispenserLocation, false, claim)).thenReturn(dispenserInClaim ? claim : null);

        Arrow arrow = mock(Arrow.class);
        when(arrow.getWorld()).thenReturn(world);
        when(arrow.getShooter()).thenReturn(dispenser);

        ProjectileHitEvent event = mock(ProjectileHitEvent.class);
        when(event.getEntity()).thenReturn(arrow);
        when(event.getHitBlock()).thenReturn(hitBlock);
        return event;
    }
}

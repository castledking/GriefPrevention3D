package me.ryanhamshire.GriefPrevention;

import com.griefprevention.claims.ClaimBounds;
import com.griefprevention.claims.ClaimSnapshot;
import com.griefprevention.test.ServerMocks;
import java.util.Collections;
import java.util.UUID;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import me.ryanhamshire.GriefPrevention.util.SchedulerUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CombatBorderTest {
    private final GriefPrevention plugin = mock(GriefPrevention.class);
    private final CombatBorder border = new CombatBorder(plugin);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final Location outside = new Location(world, 0, 64, 0);
    private final Location inside = new Location(world, 1, 64, 0);
    private final Claim claim = mock(Claim.class);
    private PlayerData data;

    @BeforeAll static void start() { Bukkit.setServer(ServerMocks.newServer()); }
    @AfterAll static void stop() { GriefPrevention.instance = null; ServerMocks.unsetBukkitServer(); }

    @BeforeEach void setup() {
        GriefPrevention.instance = plugin;
        plugin.dataStore = mock(DataStore.class);
        plugin.config_pvp_combatTimeoutSeconds = 15;
        plugin.combatBorderEnabled = true;
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        data = new PlayerData();
        data.lastPvpTimestamp = System.currentTimeMillis();
        when(plugin.dataStore.getPlayerData(id)).thenReturn(data);
        when(plugin.claimsEnabledForWorld(world)).thenReturn(true);
        when(plugin.pvpRulesApply(world)).thenReturn(true);
        when(plugin.dataStore.getClaimAt(inside, false, null)).thenReturn(claim);
        when(plugin.claimIsPvPSafeZone(claim)).thenReturn(true);
    }

    private boolean blocked(Location from, Location to) {
        PlayerMoveEvent move = new PlayerMoveEvent(player, from, to);
        border.onMove(move);
        return move.isCancelled();
    }

    @Test void disabledOrExpiredTagsAllowEntry() {
        plugin.combatBorderEnabled = false;
        assertFalse(blocked(outside, inside));
        verify(plugin.dataStore, never()).getPlayerData(any());
        plugin.combatBorderEnabled = true;
        data.lastPvpTimestamp -= 16000;
        assertFalse(blocked(outside, inside));
        data.lastPvpTimestamp = System.currentTimeMillis();
        plugin.config_pvp_combatTimeoutSeconds = 0;
        assertFalse(blocked(outside, inside));
    }

    @Test void onlyEnteringProtectedSpaceIsBlocked() {
        assertTrue(blocked(outside, inside));
        assertFalse(blocked(inside, outside));
        Location above = inside.clone().add(0, 1, 0);
        assertTrue(blocked(above, inside));
        when(plugin.dataStore.getClaimAt(above, false, null)).thenReturn(claim);
        assertFalse(blocked(above, inside));
        when(plugin.claimIsPvPSafeZone(claim)).thenReturn(false);
        assertFalse(blocked(outside, inside));
    }

    @Test void repeatedEntryStillBlockedDuringPushCooldown() {
        plugin.combatBorderPush = 0.6;
        when(player.isOnline()).thenReturn(true);
        when(player.getLocation()).thenReturn(outside);
        when(player.getVelocity()).thenReturn(new Vector(0, 0.2, 0));
        try (MockedStatic<SchedulerUtil> tasks = mockStatic(SchedulerUtil.class)) {
            assertTrue(blocked(outside, inside));
            assertTrue(blocked(outside, inside));
            verify(player, never()).setVelocity(any());
            ArgumentCaptor<Runnable> push = ArgumentCaptor.forClass(Runnable.class);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), push.capture(), eq(1L)));
            push.getValue().run();
            verify(player).setVelocity(new Vector(-0.6, 0.2, 0));
        }
    }

    @Test void pendingPushDoesNotFollowATeleport() {
        plugin.combatBorderPush = 0.6;
        when(player.isOnline()).thenReturn(true);
        try (MockedStatic<SchedulerUtil> tasks = mockStatic(SchedulerUtil.class)) {
            assertTrue(blocked(outside, inside));
            ArgumentCaptor<Runnable> push = ArgumentCaptor.forClass(Runnable.class);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), push.capture(), eq(1L)));
            when(player.getLocation()).thenReturn(outside.clone().add(12, 0, 0));
            push.getValue().run();
            verify(player, never()).setVelocity(any());
        }
    }

    @Test void barrierShowsOnlySafeAirAndRestoresCurrentBlock() {
        plugin.combatBorderGlass = true;
        when(world.getMaxHeight()).thenReturn(256);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        Block air = mock(Block.class);
        when(world.getBlockAt(1, 64, 0)).thenReturn(air);
        plugin.combatBorderRadius = 4;
        when(player.getLocation()).thenReturn(new Location(world, -3, 64, 0));
        ClaimSnapshot volume = new ClaimSnapshot(1L, "world", null, null,
                ClaimBounds.rectangle(1, 64, 0, 1, 64, 0), true, false);
        when(plugin.dataStore.nearbyClaimSnapshots(eq(world), any())).thenReturn(Collections.singletonList(volume));
        when(air.isEmpty()).thenReturn(true);
        BlockData glass = mock(BlockData.class);
        BlockData current = mock(BlockData.class);
        when(Bukkit.getServer().createBlockData(Material.RED_STAINED_GLASS)).thenReturn(glass);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        try (MockedStatic<SchedulerUtil> tasks = mockStatic(SchedulerUtil.class);
             MockedStatic<CompatUtil> regions = mockStatic(CompatUtil.class)) {
            regions.when(() -> CompatUtil.ownsChunk(world, 0, 0)).thenReturn(true);
            border.track(player);
            border.track(player);
            ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), tick.capture(), eq(1L)));
            tick.getValue().run();
            verify(player).sendBlockChange(inside, glass);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), eq(tick.getValue()), eq(3L)));

            // Repeated attempts and a stationary refresh cannot blink the preview.
            assertTrue(blocked(outside, inside));
            assertTrue(blocked(outside, inside));
            tick.getValue().run();
            verify(player, times(1)).sendBlockChange(any(), any(BlockData.class));
            when(air.getBlockData()).thenReturn(current);
            data.lastPvpTimestamp -= 16000;
            tick.getValue().run();
            tick.getValue().run();
            verify(player, times(1)).sendBlockChange(inside, current);
            assertFalse(blocked(outside, inside));
        }
    }

    @Test void disablingGlassStopsThePreviewWithoutChangingProtection() {
        plugin.combatBorderGlass = true;
        when(player.isOnline()).thenReturn(true);
        try (MockedStatic<SchedulerUtil> tasks = mockStatic(SchedulerUtil.class)) {
            border.track(player);
            ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), tick.capture(), eq(1L)));
            plugin.combatBorderGlass = false;
            tick.getValue().run();
            assertTrue(blocked(outside, inside));
            verify(plugin.dataStore, never()).nearbyClaimSnapshots(any(), any());
            tasks.verifyNoMoreInteractions();
        }
    }

    @Test void teleportBlockingIsIndependentOfPushback() {
        PlayerTeleportEvent pearl = new PlayerTeleportEvent(player, outside, inside,
                PlayerTeleportEvent.TeleportCause.ENDER_PEARL);
        border.onTeleport(pearl);
        assertFalse(pearl.isCancelled());
        plugin.combatBorderTeleports = true;
        border.onTeleport(pearl);
        assertTrue(pearl.isCancelled());
        verify(player, never()).setVelocity(any());
    }
}

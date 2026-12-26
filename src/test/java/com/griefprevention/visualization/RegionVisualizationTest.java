package com.griefprevention.visualization;

import com.griefprevention.events.BoundaryVisualizationEvent;
import com.griefprevention.test.ServerMocks;
import com.griefprevention.util.IntVector;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import me.ryanhamshire.GriefPrevention.compat.CompatUtil;
import me.ryanhamshire.GriefPrevention.util.SchedulerUtil;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RegionVisualizationTest
{
    @BeforeAll static void start() { Bukkit.setServer(ServerMocks.newServer()); }
    @AfterAll static void stop() { GriefPrevention.instance = null; ServerMocks.unsetBukkitServer(); }

    @Test
    void teleportBetweenSchedulingAndDrawingDiscardsTheOldRegion()
    {
        GriefPrevention plugin = mock(GriefPrevention.class);
        GriefPrevention.instance = plugin;
        plugin.dataStore = mock(DataStore.class);
        PluginManager manager = mock(PluginManager.class);
        when(Bukkit.getServer().getPluginManager()).thenReturn(manager);
        World world = mock(World.class);
        Player player = mock(Player.class);
        when(player.getWorld()).thenReturn(world);
        when(player.isOnline()).thenReturn(true);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        PlayerData data = mock(PlayerData.class);
        when(plugin.dataStore.getPlayerData(player.getUniqueId())).thenReturn(data);
        Block block = mock(Block.class);
        when(world.getBlockAt(100, 100, 100)).thenReturn(block);

        IntVector center = new IntVector(100, 100, 100);
        BoundaryVisualization view = mock(BoundaryVisualization.class,
                withSettings().useConstructor(world, center, 100).defaultAnswer(CALLS_REAL_METHODS));
        BoundaryVisualizationEvent event = mock(BoundaryVisualizationEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getCenter()).thenReturn(center);
        when(event.getProvider()).thenReturn((level, origin, height) -> view);
        Boundary boundary = mock(Boundary.class);
        when(event.getBoundaries()).thenReturn(new ArrayList<>(Collections.singletonList(boundary)));

        try (MockedStatic<CompatUtil> regions = mockStatic(CompatUtil.class);
             MockedStatic<SchedulerUtil> tasks = mockStatic(SchedulerUtil.class))
        {
            regions.when(() -> CompatUtil.ownsChunk(world, 6, 6)).thenReturn(true, false);
            BoundaryVisualization.callAndVisualize(event);
            ArgumentCaptor<Runnable> queued = ArgumentCaptor.forClass(Runnable.class);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), queued.capture(), eq(1L)));
            queued.getValue().run();
            verify(view, never()).draw(any(), any());
            verify(data, never()).setVisibleBoundaries(any());
        }
    }

    @Test
    void glowRefreshPreservesAllBoundariesOriginHeightAndExpiry()
    {
        GriefPrevention plugin = mock(GriefPrevention.class);
        GriefPrevention.instance = plugin;
        plugin.dataStore = mock(DataStore.class);
        PluginManager manager = mock(PluginManager.class);
        when(Bukkit.getServer().getPluginManager()).thenReturn(manager);
        World world = mock(World.class);
        Player player = mock(Player.class);
        when(player.getWorld()).thenReturn(world);
        when(player.isOnline()).thenReturn(true);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        PlayerData data = mock(PlayerData.class);
        when(plugin.dataStore.getPlayerData(player.getUniqueId())).thenReturn(data);
        IntVector origin = new IntVector(80, 62, 48);
        when(player.getLocation()).thenReturn(new org.bukkit.Location(world, 85, 65, 52));
        when(world.getBlockAt(80, 62, 48)).thenReturn(mock(Block.class));
        Boundary first = mock(Boundary.class);
        Boundary nearby = mock(Boundary.class);
        BoundaryVisualization original = mock(BoundaryVisualization.class,
                withSettings().useConstructor(world, origin, 84).defaultAnswer(CALLS_REAL_METHODS));
        BoundaryVisualization refreshed = mock(BoundaryVisualization.class,
                withSettings().useConstructor(world, origin, 84).defaultAnswer(CALLS_REAL_METHODS));
        BoundaryVisualizationEvent initial = mock(BoundaryVisualizationEvent.class);
        when(initial.getPlayer()).thenReturn(player);
        when(initial.getCenter()).thenReturn(origin);
        when(initial.getProvider()).thenReturn((level, pos, height) -> original);
        when(initial.getBoundaries()).thenReturn(new ArrayList<>(java.util.Arrays.asList(first, nearby)));
        doAnswer(call -> {
            BoundaryVisualizationEvent event = call.getArgument(0);
            event.setProvider((level, pos, height) -> {
                assertSame(world, level);
                assertSame(origin, pos);
                assertEquals(84, height);
                return refreshed;
            });
            return null;
        }).when(manager).callEvent(argThat(event -> event != initial));
        try (MockedStatic<CompatUtil> regions = mockStatic(CompatUtil.class);
             MockedStatic<SchedulerUtil> tasks = mockStatic(SchedulerUtil.class))
        {
            regions.when(() -> CompatUtil.ownsChunk(world, 5, 3)).thenReturn(true);
            BoundaryVisualization.refreshGlow(player, data);
            verifyNoInteractions(manager);
            BoundaryVisualization.callAndVisualize(initial);
            ArgumentCaptor<Runnable> queued = ArgumentCaptor.forClass(Runnable.class);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), queued.capture(), eq(1L)));
            queued.getValue().run();
            when(data.getVisibleBoundaries()).thenReturn(original);
            BoundaryVisualization.refreshGlow(player, data);
            verify(data).setVisibleBoundaries(refreshed);
            verify(data, never()).setVisibleBoundaries(null);
            verify(refreshed).draw(player, first);
            verify(refreshed).draw(player, nearby);

            when(data.getVisibleBoundaries()).thenReturn(refreshed);
            tasks.verify(() -> SchedulerUtil.runLaterEntity(eq(plugin), eq(player), queued.capture(), eq(1200L)));
            queued.getValue().run();
            verify(data).setVisibleBoundaries(null);
        }
    }

    @Test
    void loadedMarkerRequiresOwnershipOfItsOwnChunk()
    {
        World world = mock(World.class);
        IntVector origin = new IntVector(0, 64, 0);
        BlockBoundaryVisualization view = mock(BlockBoundaryVisualization.class,
                withSettings().useConstructor(world, origin, 64).defaultAnswer(CALLS_REAL_METHODS));
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        try (MockedStatic<CompatUtil> regions = mockStatic(CompatUtil.class))
        {
            regions.when(() -> CompatUtil.ownsChunk(world, 0, 0)).thenReturn(true);
            assertTrue(view.canReadMarker(origin));
            assertFalse(view.canReadMarker(new IntVector(-1, 64, 0)));
        }
    }
}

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
